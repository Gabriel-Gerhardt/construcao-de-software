package br.pucrs.pulsepass.checkout.domain;

/** Transição fora da FSM do pedido (RNF04). É rejeitada e registrada em log e métrica. */
public class TransicaoInvalidaException extends RuntimeException {

  private final Pedido.Estado de;
  private final Pedido.Estado para;

  public TransicaoInvalidaException(Pedido.Estado de, Pedido.Estado para) {
    super("Transição inválida: " + de + " → " + para);
    this.de = de;
    this.para = para;
  }

  public Pedido.Estado de() {
    return de;
  }

  public Pedido.Estado para() {
    return para;
  }
}
