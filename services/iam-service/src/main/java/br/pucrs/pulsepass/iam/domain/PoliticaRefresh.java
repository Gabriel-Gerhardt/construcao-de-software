package br.pucrs.pulsepass.iam.domain;

import java.time.Duration;

/**
 * Decide o que fazer num {@code POST /auth/refresh} (ADR-004, itens 4 e 5; RNF19).
 *
 * <p>Um identificador já trocado que reaparece indica roubo: a família inteira é revogada. Há uma
 * janela curta de tolerância para duas abas que renovam ao mesmo tempo com o mesmo cookie: a
 * segunda recebe 401 sem revogar, e o navegador já terá o cookie novo na próxima tentativa.
 * [Decisão do grupo, Pacote 4]
 */
public final class PoliticaRefresh {

  /** Duração da sessão (TTL do refresh guardado). */
  public static final Duration DURACAO_SESSAO = Duration.ofHours(8);

  /** Tolerância para corrida entre abas. */
  public static final Duration TOLERANCIA_CORRIDA = Duration.ofSeconds(10);

  /** Situação do identificador recebido. */
  public enum Situacao {
    ATIVA,
    JA_USADA,
    DESCONHECIDA
  }

  /** O que fazer. */
  public enum Acao {
    RENOVAR,
    RECUSAR,
    RECUSAR_SEM_REVOGAR,
    REVOGAR_FAMILIA
  }

  private PoliticaRefresh() {}

  /**
   * @param situacao estado do identificador no Redis
   * @param desdeUso quanto tempo passou desde que o identificador foi trocado (só em JA_USADA)
   */
  public static Acao decidir(Situacao situacao, Duration desdeUso) {
    return switch (situacao) {
      case ATIVA -> Acao.RENOVAR;
      case DESCONHECIDA -> Acao.RECUSAR;
      case JA_USADA ->
          desdeUso != null && !desdeUso.isNegative() && desdeUso.compareTo(TOLERANCIA_CORRIDA) <= 0
              ? Acao.RECUSAR_SEM_REVOGAR
              : Acao.REVOGAR_FAMILIA;
    };
  }

  /**
   * Só aceita redirecionamentos relativos ao próprio site (evita <i>open redirect</i> no login).
   */
  public static String destinoSeguro(String destino) {
    if (destino == null
        || destino.isBlank()
        || !destino.startsWith("/")
        || destino.startsWith("//")
        || destino.contains("\\")
        || destino.contains("\r")
        || destino.contains("\n")) {
      return "/";
    }
    return destino;
  }
}
