package br.pucrs.pulsepass.iam.application;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.outbox.OutboxWriter;
import br.pucrs.pulsepass.iam.application.port.Portas.IamRepositorio;
import br.pucrs.pulsepass.iam.application.port.Portas.ProvedorIdentidade;
import br.pucrs.pulsepass.iam.application.port.Portas.SessaoStore;
import br.pucrs.pulsepass.iam.application.port.Portas.UsuarioResumo;
import br.pucrs.pulsepass.iam.domain.Papel;
import br.pucrs.pulsepass.iam.domain.RegraIamException;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador.Decisao;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador.Estado;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Governança de contas (módulo 1): solicitação e aprovação de organizadores (US05, US06), papéis
 * (US07) e trilha de auditoria (US08). O Keycloak é a fonte de verdade dos papéis; o banco do IAM
 * guarda a cópia para consulta e a auditoria.
 */
@Service
public class GestaoContas {

  private final IamRepositorio repo;
  private final ProvedorIdentidade keycloak;
  private final SessaoStore sessoes;
  private final OutboxWriter outbox;
  private final Clock clock;
  private final Duration vidaAccessToken;

  public GestaoContas(
      IamRepositorio repo,
      ProvedorIdentidade keycloak,
      SessaoStore sessoes,
      OutboxWriter outbox,
      Clock clock,
      @Value("${pulsepass.iam.vida-access-token:PT5M}") Duration vidaAccessToken) {
    this.repo = repo;
    this.keycloak = keycloak;
    this.sessoes = sessoes;
    this.outbox = outbox;
    this.clock = clock;
    this.vidaAccessToken = vidaAccessToken;
  }

  /** US05: cliente pede conta de organizador. */
  @Transactional
  public SolicitacaoOrganizador solicitar(
      UUID usuarioId, String razaoSocial, String documento, String ip) {
    Instant agora = Instant.now(clock);
    Optional<SolicitacaoOrganizador> existente = repo.solicitacao(usuarioId);
    SolicitacaoOrganizador s;
    Estado anterior = null;
    if (existente.isPresent()) {
      s = existente.get();
      anterior = s.estado();
      s.reenviar(razaoSocial, documento, agora);
    } else {
      s = SolicitacaoOrganizador.nova(usuarioId, razaoSocial, documento, agora);
    }
    if (!repo.salvar(s, anterior)) {
      throw new RegraIamException("CONFLITO", "Solicitação alterada por outra requisição");
    }
    repo.auditar(usuarioId, "SOLICITACAO_ORGANIZADOR", "SUCESSO", ip, s.razaoSocial(), agora);
    return s;
  }

  public Optional<SolicitacaoOrganizador> minhaSolicitacao(UUID usuarioId) {
    return repo.solicitacao(usuarioId);
  }

  public List<SolicitacaoOrganizador> solicitacoes(Estado estado) {
    return repo.solicitacoes(estado);
  }

  /**
   * US06: o admin aprova, recusa ou bloqueia. O papel {@code organizador} é concedido/removido no
   * Keycloak dentro da transação: se o Keycloak falhar, nada é gravado. Bloqueio encerra as sessões
   * do usuário e invalida os tokens já emitidos no Gateway.
   */
  @Transactional
  public SolicitacaoOrganizador decidir(
      UUID admin, UUID usuarioId, Decisao decisao, String motivo, String ip) {
    Instant agora = Instant.now(clock);
    SolicitacaoOrganizador s =
        repo.solicitacao(usuarioId)
            .orElseThrow(
                () -> new RegraIamException("NAO_ENCONTRADO", "Solicitação não encontrada"));
    Estado anterior = s.estado();
    Estado novo = s.decidir(decisao, admin, motivo, agora);
    if (!repo.salvar(s, anterior)) {
      throw new RegraIamException("CONFLITO", "Solicitação alterada por outra requisição");
    }
    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("usuarioId", usuarioId.toString());
    dados.put("adminId", admin.toString());
    dados.put("estado", novo.name());
    if (motivo != null) {
      dados.put("motivo", motivo);
    }
    if (novo == Estado.APROVADO) {
      keycloak.conceder(usuarioId, Papel.ORGANIZADOR);
      outbox.gravar(evento("OrganizadorAprovado", usuarioId, dados));
    } else if (novo == Estado.BLOQUEADO) {
      keycloak.remover(usuarioId, Papel.ORGANIZADOR);
      keycloak.encerrarTodas(usuarioId);
      sessoes.revogarTokensDoUsuario(usuarioId, agora, vidaAccessToken);
      outbox.gravar(evento("OrganizadorBloqueado", usuarioId, dados));
    }
    repo.auditar(
        usuarioId,
        "APROVACAO",
        "SUCESSO",
        ip,
        decisao + " por " + admin + (motivo == null ? "" : ": " + motivo),
        agora);
    return s;
  }

  /**
   * US07: o admin define os papéis CLIENTE/OPERADOR/ADMIN de um usuário. ORGANIZADOR só muda pelo
   * fluxo de aprovação; o admin não remove o próprio ADMIN. [Decisão do grupo, Pacote 4]
   */
  @Transactional
  public Set<Papel> alterarPapeis(UUID admin, UUID usuarioId, Set<Papel> desejados, String ip) {
    Instant agora = Instant.now(clock);
    Set<Papel> atuais = keycloak.papeis(usuarioId);
    Set<Papel> alvo = desejados.isEmpty() ? EnumSet.noneOf(Papel.class) : EnumSet.copyOf(desejados);
    if (alvo.contains(Papel.ORGANIZADOR) != atuais.contains(Papel.ORGANIZADOR)) {
      throw new RegraIamException(
          "ORGANIZADOR_VIA_APROVACAO",
          "O papel organizador é concedido ou removido pela aprovação de solicitações");
    }
    if (admin.equals(usuarioId) && !alvo.contains(Papel.ADMIN)) {
      throw new RegraIamException("AUTO_REBAIXAMENTO", "Admin não remove o próprio papel admin");
    }
    for (Papel p : alvo) {
      if (!atuais.contains(p)) {
        keycloak.conceder(usuarioId, p);
      }
    }
    for (Papel p : atuais) {
      if (!alvo.contains(p)) {
        keycloak.remover(usuarioId, p);
      }
    }
    boolean perdeuAlgum = atuais.stream().anyMatch(p -> !alvo.contains(p));
    if (perdeuAlgum) {
      // Papel removido vale em ≤ 5 s: tokens antigos passam a ser recusados no Gateway.
      sessoes.revogarTokensDoUsuario(usuarioId, agora, vidaAccessToken);
    }
    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("usuarioId", usuarioId.toString());
    dados.put("adminId", admin.toString());
    dados.put("antes", atuais.stream().map(Enum::name).sorted().toList());
    dados.put("depois", alvo.stream().map(Enum::name).sorted().toList());
    outbox.gravar(evento("PapeisAlterados", usuarioId, dados));
    repo.auditar(
        usuarioId, "PAPEL", "SUCESSO", ip, "por " + admin + ": " + atuais + " → " + alvo, agora);
    return alvo;
  }

  public List<UsuarioResumo> usuarios(String busca) {
    return repo.usuarios(busca, 100);
  }

  /** Operadores disponíveis para o organizador vincular a um evento. */
  public List<UsuarioResumo> operadores() {
    return keycloak.comPapel(Papel.OPERADOR);
  }

  private DomainEvent evento(String tipo, UUID usuarioId, Map<String, Object> dados) {
    return new DomainEvent(
        Topicos.IAM_CONTAS,
        usuarioId.toString(),
        tipo,
        usuarioId,
        Instant.now(clock).toEpochMilli(),
        usuarioId,
        dados);
  }
}
