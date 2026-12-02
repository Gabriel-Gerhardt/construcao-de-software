package br.pucrs.pulsepass.telemetry.domain;

/**
 * Funil visualizou → reservou → pagou (US36) e ocupação (US34).
 *
 * @param visualizacoes visualizações do evento
 * @param reservas reservas criadas
 * @param pagos pedidos pagos
 * @param ingressos ingressos vendidos
 * @param capacidade capacidade total do evento (0 se desconhecida)
 */
public record Funil(
    long visualizacoes, long reservas, long pagos, long ingressos, long capacidade) {

  /** Reservas / visualizações, em %. */
  public double taxaReserva() {
    return percentual(reservas, visualizacoes);
  }

  /** Pagos / reservas, em %. */
  public double taxaPagamento() {
    return percentual(pagos, reservas);
  }

  /** Pagos / visualizações, em %. */
  public double conversao() {
    return percentual(pagos, visualizacoes);
  }

  /** Ingressos vendidos / capacidade, em %. */
  public double ocupacao() {
    return percentual(ingressos, capacidade);
  }

  static double percentual(long parte, long todo) {
    if (todo <= 0) {
      return 0.0;
    }
    return Math.round(Math.min(parte, todo) * 1000.0 / todo) / 10.0;
  }
}
