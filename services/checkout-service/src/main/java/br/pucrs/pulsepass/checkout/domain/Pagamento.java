package br.pucrs.pulsepass.checkout.domain;

import java.util.UUID;

/**
 * Tentativa de pagamento. O {@code id} também é a Idempotency-Key enviada ao gateway: repetir a
 * chamada nunca gera nova cobrança (ADR-003).
 *
 * @param id identificador (chave de idempotência no gateway)
 * @param pedidoId pedido
 * @param estado estado
 * @param valorCentavos valor
 * @param referencia referência devolvida pelo gateway
 */
public record Pagamento(
    UUID id, UUID pedidoId, Estado estado, long valorCentavos, String referencia) {

  /** Estados do pagamento (documento 2, seção 2.5). */
  public enum Estado {
    AUTORIZANDO,
    AUTORIZADO,
    CAPTURADO,
    RECUSADO,
    CANCELADO,
    ESTORNO_SOLICITADO;

    /** Transições permitidas do pagamento. */
    public boolean podeIrPara(Estado novo) {
      return switch (this) {
        case AUTORIZANDO -> novo == AUTORIZADO || novo == RECUSADO || novo == CANCELADO;
        case AUTORIZADO -> novo == CAPTURADO || novo == CANCELADO;
        case CAPTURADO -> novo == ESTORNO_SOLICITADO;
        case RECUSADO, CANCELADO, ESTORNO_SOLICITADO -> false;
      };
    }
  }

  public Pagamento {
    if (id == null || pedidoId == null || estado == null) {
      throw new IllegalArgumentException("id, pedido e estado são obrigatórios");
    }
    if (valorCentavos <= 0) {
      throw new IllegalArgumentException("valor deve ser positivo");
    }
  }

  public Pagamento mudarPara(Estado novo, String referenciaGateway) {
    if (!estado.podeIrPara(novo)) {
      throw new IllegalStateException("Pagamento " + estado + " não pode ir para " + novo);
    }
    return new Pagamento(
        id,
        pedidoId,
        novo,
        valorCentavos,
        referenciaGateway == null ? referencia : referenciaGateway);
  }
}
