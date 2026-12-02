package br.pucrs.pulsepass.telemetry.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Traduz um evento de domínio no incremento dos contadores do funil e de vendas (US34, US36). Só um
 * tipo de evento conta cada etapa, para não contar em dobro (ex.: a expiração conta pela {@code
 * ReservaExpirada}, não pelo {@code PedidoExpirado}).
 */
public final class Contabilizacao {

  private Contabilizacao() {}

  /** Contadores somados num minuto de um evento. */
  public record Incremento(
      int visualizacoes,
      int checkouts,
      int reservas,
      int pagos,
      int ingressos,
      int expirados,
      int liberadas,
      int checkins,
      long receitaCentavos) {

    public static final Incremento NENHUM = new Incremento(0, 0, 0, 0, 0, 0, 0, 0, 0);

    public boolean vazio() {
      return equals(NENHUM);
    }
  }

  /**
   * @param tipo tipo do evento ({@code EventEnvelope.tipo})
   * @param itens quantidade de itens (ingressos) do pedido, quando houver
   * @param totalCentavos valor do pedido, quando houver
   */
  public static Incremento de(String tipo, int itens, long totalCentavos) {
    if (tipo == null) {
      return Incremento.NENHUM;
    }
    return switch (tipo) {
      case "EventoVisualizado" -> new Incremento(1, 0, 0, 0, 0, 0, 0, 0, 0);
      case "CheckoutIniciado" -> new Incremento(0, 1, 0, 0, 0, 0, 0, 0, 0);
      case "ReservaCriada" -> new Incremento(0, 0, 1, 0, 0, 0, 0, 0, 0);
      case "PagamentoConfirmado" ->
          new Incremento(0, 0, 0, 1, Math.max(0, itens), 0, 0, 0, Math.max(0, totalCentavos));
      case "ReservaExpirada" -> new Incremento(0, 0, 0, 0, 0, 1, 0, 0, 0);
      case "ReservaLiberada" -> new Incremento(0, 0, 0, 0, 0, 0, 1, 0, 0);
      case "IngressoUtilizado" -> new Incremento(0, 0, 0, 0, 0, 0, 0, 1, 0);
      default -> Incremento.NENHUM;
    };
  }

  /** Balde de um minuto em que o evento é somado. */
  public static Instant minuto(Instant ocorridoEm) {
    return ocorridoEm.truncatedTo(ChronoUnit.MINUTES);
  }
}
