package br.pucrs.pulsepass.iam.application.port;

import br.pucrs.pulsepass.iam.domain.Papel;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Portas de saída do IAM. */
public final class Portas {

  private Portas() {}

  /** Tokens devolvidos pelo Keycloak. */
  public record Tokens(String accessToken, long expiraEmSegundos, String refreshToken) {}

  /** Identidade lida (e validada) do access token. */
  public record Identidade(UUID id, String nome, String email, String sid, Set<Papel> papeis) {}

  /** Usuário resumido para listagens. */
  public record UsuarioResumo(UUID id, String nome, String email, Set<Papel> papeis) {}

  /** Login em andamento (state → verificador PKCE e destino). */
  public record LoginPendente(String verificador, String destino) {}

  /** Sessão guardada no Redis; o refresh token está cifrado. */
  public record SessaoGuardada(
      String id,
      String familia,
      UUID usuarioId,
      String sid,
      String refreshCifrado,
      Instant criadaEm) {}

  /** Registro de auditoria (append-only, RNF21). */
  public record Auditoria(
      long id,
      UUID usuarioId,
      String tipo,
      String resultado,
      String ip,
      String detalhe,
      Instant ocorridoEm) {}

  /** Recusa do Keycloak (refresh expirado/revogado, código inválido). */
  public static class TokenRecusadoException extends RuntimeException {
    public TokenRecusadoException(String msg) {
      super(msg);
    }
  }

  /** Keycloak: OIDC e Admin API. */
  public interface ProvedorIdentidade {

    String urlAutorizacao(String state, String desafioPkce);

    Tokens trocarCodigo(String codigo, String verificador);

    Tokens renovar(String refreshToken);

    void encerrar(String refreshToken);

    /** Encerra todas as sessões do usuário no Keycloak. */
    void encerrarTodas(UUID usuarioId);

    Set<Papel> papeis(UUID usuarioId);

    void conceder(UUID usuarioId, Papel papel);

    void remover(UUID usuarioId, Papel papel);

    List<UsuarioResumo> comPapel(Papel papel);
  }

  /** Valida o access token recém-obtido e extrai a identidade. */
  public interface LeitorToken {
    Identidade ler(String accessToken);
  }

  /** Estado de login e sessões no Redis (ADR-004). */
  public interface SessaoStore {

    void guardarLogin(String state, LoginPendente l, Duration ttl);

    /** Lê e apaga (GETDEL): o state só vale uma vez. */
    Optional<LoginPendente> consumirLogin(String state);

    void guardar(SessaoGuardada s, Duration ttl);

    /** Lê e apaga de forma atômica: só um refresh concorrente "ganha" o identificador. */
    Optional<SessaoGuardada> consumir(String id);

    /** Marca o identificador trocado com a família, o usuário e o instante da troca. */
    void marcarUsada(String id, String familia, UUID usuarioId, Instant quando, Duration ttl);

    /** Família e instante de troca de um identificador já usado. */
    Optional<UsoAnterior> usada(String id);

    /** Apaga todas as sessões da família e devolve os {@code sid} envolvidos. */
    Set<String> revogarFamilia(String familia);

    /** Lista de revogação consultada pelo Gateway (revogação ≤ 5 s). */
    void revogarSid(String sid, Duration ttl);

    /** Tokens do usuário emitidos antes de agora deixam de valer no Gateway. */
    void revogarTokensDoUsuario(UUID usuarioId, Instant desde, Duration ttl);

    /** Uso anterior de um identificador. */
    record UsoAnterior(String familia, UUID usuarioId, Instant quando) {}
  }

  /** Persistência do IAM. */
  public interface IamRepositorio {

    void upsertUsuario(UUID id, String nome, String email, Set<Papel> papeis);

    List<UsuarioResumo> usuarios(String busca, int limite);

    Optional<UsuarioResumo> usuario(UUID id);

    Optional<SolicitacaoOrganizador> solicitacao(UUID usuarioId);

    /** Insere ou atualiza; a atualização só passa se o estado anterior conferir. */
    boolean salvar(SolicitacaoOrganizador s, SolicitacaoOrganizador.Estado anterior);

    List<SolicitacaoOrganizador> solicitacoes(SolicitacaoOrganizador.Estado estado);

    void auditar(
        UUID usuarioId, String tipo, String resultado, String ip, String detalhe, Instant quando);

    List<Auditoria> auditoria(UUID usuarioId, String tipo, int pagina, int tamanho);
  }
}
