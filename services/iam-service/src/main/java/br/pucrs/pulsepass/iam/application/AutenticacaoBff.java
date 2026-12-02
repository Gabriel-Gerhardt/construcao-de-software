package br.pucrs.pulsepass.iam.application;

import br.pucrs.pulsepass.iam.application.port.Portas.IamRepositorio;
import br.pucrs.pulsepass.iam.application.port.Portas.Identidade;
import br.pucrs.pulsepass.iam.application.port.Portas.LeitorToken;
import br.pucrs.pulsepass.iam.application.port.Portas.LoginPendente;
import br.pucrs.pulsepass.iam.application.port.Portas.ProvedorIdentidade;
import br.pucrs.pulsepass.iam.application.port.Portas.SessaoGuardada;
import br.pucrs.pulsepass.iam.application.port.Portas.SessaoStore;
import br.pucrs.pulsepass.iam.application.port.Portas.TokenRecusadoException;
import br.pucrs.pulsepass.iam.application.port.Portas.Tokens;
import br.pucrs.pulsepass.iam.domain.CifraSessao;
import br.pucrs.pulsepass.iam.domain.Papel;
import br.pucrs.pulsepass.iam.domain.PoliticaRefresh;
import br.pucrs.pulsepass.iam.domain.PoliticaRefresh.Acao;
import br.pucrs.pulsepass.iam.domain.PoliticaRefresh.Situacao;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * BFF de autenticação (ADR-004): Authorization Code + PKCE com o Keycloak, refresh token cifrado no
 * Redis, rotação com detecção de reuso e revogação.
 */
@Service
public class AutenticacaoBff {

  private static final Logger LOG = LoggerFactory.getLogger(AutenticacaoBff.class);
  private static final Duration TTL_LOGIN = Duration.ofMinutes(5);

  /** Sessão renovada: o que a SPA recebe (nunca o refresh token). */
  public record SessaoAtiva(
      String sessaoId, String accessToken, Instant expiraEm, UsuarioView usuario) {}

  /** Usuário logado. */
  public record UsuarioView(UUID id, String nome, String email, Set<Papel> papeis) {}

  /** Resultado do callback. */
  public record Callback(String sessaoId, String destino) {}

  /** Recusa de sessão (HTTP 401). */
  public static class SessaoInvalidaException extends RuntimeException {
    public SessaoInvalidaException(String msg) {
      super(msg);
    }
  }

  private final ProvedorIdentidade keycloak;
  private final LeitorToken leitor;
  private final SessaoStore sessoes;
  private final IamRepositorio repo;
  private final CifraSessao cifra;
  private final Clock clock;
  private final MeterRegistry metricas;
  private final Duration vidaAccessToken;
  private final SecureRandom aleatorio = new SecureRandom();

  public AutenticacaoBff(
      ProvedorIdentidade keycloak,
      LeitorToken leitor,
      SessaoStore sessoes,
      IamRepositorio repo,
      CifraSessao cifra,
      Clock clock,
      MeterRegistry metricas,
      @org.springframework.beans.factory.annotation.Value("${pulsepass.iam.vida-access-token:PT5M}")
          Duration vidaAccessToken) {
    this.keycloak = keycloak;
    this.leitor = leitor;
    this.sessoes = sessoes;
    this.repo = repo;
    this.cifra = cifra;
    this.clock = clock;
    this.metricas = metricas;
    this.vidaAccessToken = vidaAccessToken;
  }

  /** Inicia o login: guarda state + verificador PKCE e devolve a URL do Keycloak. */
  public String iniciarLogin(String destino) {
    String state = CifraSessao.novoIdentificador(aleatorio);
    String verificador = CifraSessao.novoIdentificador(aleatorio);
    sessoes.guardarLogin(
        state, new LoginPendente(verificador, PoliticaRefresh.destinoSeguro(destino)), TTL_LOGIN);
    return keycloak.urlAutorizacao(state, desafio(verificador));
  }

  /** Callback do Keycloak: troca o código, cria a sessão e audita o login. */
  public Callback concluirLogin(String codigo, String state, String erro, String ip) {
    Instant agora = Instant.now(clock);
    Optional<LoginPendente> pendente =
        state == null ? Optional.empty() : sessoes.consumirLogin(state);
    if (erro != null || codigo == null || pendente.isEmpty()) {
      repo.auditar(
          null,
          "FALHA_LOGIN",
          "FALHA",
          ip,
          erro != null ? "keycloak: " + erro : "state inválido ou expirado",
          agora);
      metricas.counter("iam_logins_total", "resultado", "falha").increment();
      throw new SessaoInvalidaException("Login não concluído");
    }
    Tokens t;
    try {
      t = keycloak.trocarCodigo(codigo, pendente.get().verificador());
    } catch (TokenRecusadoException e) {
      repo.auditar(null, "FALHA_LOGIN", "FALHA", ip, "código recusado", agora);
      metricas.counter("iam_logins_total", "resultado", "falha").increment();
      throw new SessaoInvalidaException("Código de autorização recusado");
    }
    Identidade id = leitor.ler(t.accessToken());
    String sessaoId = CifraSessao.novoIdentificador(aleatorio);
    String familia = UUID.randomUUID().toString();
    guardar(sessaoId, familia, id, t.refreshToken(), agora);
    repo.upsertUsuario(id.id(), id.nome(), id.email(), id.papeis());
    repo.auditar(id.id(), "LOGIN", "SUCESSO", ip, null, agora);
    metricas.counter("iam_logins_total", "resultado", "sucesso").increment();
    return new Callback(sessaoId, pendente.get().destino());
  }

  /** {@code POST /auth/refresh}: rotação do identificador e do refresh token (RNF19). */
  public SessaoAtiva renovar(String sessaoId, String ip) {
    Instant agora = Instant.now(clock);
    if (sessaoId == null || sessaoId.isBlank()) {
      throw new SessaoInvalidaException("Sem sessão");
    }
    Optional<SessaoGuardada> atual = sessoes.consumir(sessaoId);
    if (atual.isEmpty()) {
      Optional<SessaoStore.UsoAnterior> uso = sessoes.usada(sessaoId);
      Acao acao =
          PoliticaRefresh.decidir(
              uso.isPresent() ? Situacao.JA_USADA : Situacao.DESCONHECIDA,
              uso.map(u -> Duration.between(u.quando(), agora)).orElse(null));
      if (acao == Acao.REVOGAR_FAMILIA) {
        Set<String> sids = sessoes.revogarFamilia(uso.get().familia());
        sids.forEach(sid -> sessoes.revogarSid(sid, vidaAccessToken));
        if (uso.get().usuarioId() != null) {
          // Não depende do claim "sid": derruba todo access token do usuário emitido até agora.
          sessoes.revogarTokensDoUsuario(uso.get().usuarioId(), agora, vidaAccessToken);
        }
        repo.auditar(
            null,
            "REVOGACAO",
            "SUCESSO",
            ip,
            "reuso de refresh detectado; família " + uso.get().familia() + " revogada",
            agora);
        metricas.counter("iam_refresh_reuso_total").increment();
        LOG.warn("Reuso de identificador de sessão: família {} revogada", uso.get().familia());
      }
      throw new SessaoInvalidaException("Sessão inválida ou expirada");
    }
    SessaoGuardada s = atual.get();
    sessoes.marcarUsada(
        sessaoId, s.familia(), s.usuarioId(), agora, PoliticaRefresh.DURACAO_SESSAO);
    Tokens t;
    try {
      t = keycloak.renovar(cifra.decifrar(s.refreshCifrado(), s.id()));
    } catch (TokenRecusadoException | IllegalArgumentException e) {
      repo.auditar(s.usuarioId(), "REFRESH", "FALHA", ip, e.getMessage(), agora);
      throw new SessaoInvalidaException("Sessão encerrada no provedor");
    }
    Identidade id = leitor.ler(t.accessToken());
    String novoId = CifraSessao.novoIdentificador(aleatorio);
    guardar(novoId, s.familia(), id, t.refreshToken(), s.criadaEm());
    repo.upsertUsuario(id.id(), id.nome(), id.email(), id.papeis());
    repo.auditar(id.id(), "REFRESH", "SUCESSO", ip, null, agora);
    return new SessaoAtiva(
        novoId,
        t.accessToken(),
        agora.plusSeconds(t.expiraEmSegundos()),
        new UsuarioView(id.id(), id.nome(), id.email(), id.papeis()));
  }

  /** {@code POST /auth/logout}: apaga a sessão, encerra no Keycloak e revoga o {@code sid}. */
  public void sair(String sessaoId, String ip) {
    Instant agora = Instant.now(clock);
    if (sessaoId == null || sessaoId.isBlank()) {
      return;
    }
    Optional<SessaoGuardada> s = sessoes.consumir(sessaoId);
    if (s.isEmpty()) {
      return; // logout idempotente
    }
    sessoes.revogarFamilia(s.get().familia());
    if (s.get().sid() != null) {
      sessoes.revogarSid(s.get().sid(), vidaAccessToken);
    }
    sessoes.revogarTokensDoUsuario(s.get().usuarioId(), agora, vidaAccessToken);
    try {
      keycloak.encerrar(cifra.decifrar(s.get().refreshCifrado(), s.get().id()));
    } catch (RuntimeException e) {
      LOG.info("Keycloak não encerrou a sessão (já expirada?): {}", e.getMessage());
    }
    repo.auditar(s.get().usuarioId(), "LOGOUT", "SUCESSO", ip, null, agora);
  }

  private void guardar(
      String sessaoId, String familia, Identidade id, String refresh, Instant criadaEm) {
    Duration restante =
        PoliticaRefresh.DURACAO_SESSAO.minus(Duration.between(criadaEm, Instant.now(clock)));
    if (restante.isNegative() || restante.isZero()) {
      throw new SessaoInvalidaException("Sessão excedeu a duração máxima");
    }
    sessoes.guardar(
        new SessaoGuardada(
            sessaoId, familia, id.id(), id.sid(), cifra.cifrar(refresh, sessaoId), criadaEm),
        restante);
  }

  static String desafio(String verificador) {
    try {
      byte[] h =
          MessageDigest.getInstance("SHA-256")
              .digest(verificador.getBytes(StandardCharsets.US_ASCII));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(h);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
