package br.pucrs.pulsepass.ticket.domain;

import java.util.UUID;

/** Regras de validação na portaria (US29, RNF22). */
public final class Validacao {

  private Validacao() {}

  /** Resultado mostrado ao operador. */
  public enum Resultado {
    /** Verde: acesso liberado; ingresso passa a Utilizado. */
    LIBERADO,
    /** Amarelo: já utilizado em data/hora. */
    JA_UTILIZADO,
    /** Vermelho: assinatura inválida, de outro evento ou ainda não emitido. */
    INVALIDO,
    /** Operador não vinculado ao evento (HTTP 403). */
    NAO_AUTORIZADO
  }

  /** Estados do ingresso. */
  public enum EstadoIngresso {
    PENDENTE,
    EMITIDO,
    UTILIZADO
  }

  /**
   * Pré-checagem antes da marcação atômica de uso.
   *
   * @param assinaturaValida a assinatura do QR confere
   * @param eventoDoQr evento gravado no QR
   * @param eventoSelecionado evento que o operador está validando
   * @param operadorVinculado o operador está vinculado ao evento
   * @param estadoAtual estado do ingresso no banco ({@code null} se não existe)
   * @return {@code null} se pode tentar marcar como utilizado; senão o resultado final
   */
  public static Resultado preChecar(
      boolean assinaturaValida,
      UUID eventoDoQr,
      UUID eventoSelecionado,
      boolean operadorVinculado,
      EstadoIngresso estadoAtual) {
    if (!assinaturaValida || estadoAtual == null) {
      return Resultado.INVALIDO;
    }
    if (!operadorVinculado) {
      return Resultado.NAO_AUTORIZADO;
    }
    if (eventoSelecionado != null && !eventoSelecionado.equals(eventoDoQr)) {
      return Resultado.INVALIDO;
    }
    return switch (estadoAtual) {
      case PENDENTE -> Resultado.INVALIDO;
      case UTILIZADO -> Resultado.JA_UTILIZADO;
      case EMITIDO -> null;
    };
  }

  /** Código curto e legível do ingresso para busca na portaria (US30). */
  public static String codigo(UUID ingressoId) {
    String hex = ingressoId.toString().replace("-", "").toUpperCase();
    return hex.substring(hex.length() - 10);
  }
}
