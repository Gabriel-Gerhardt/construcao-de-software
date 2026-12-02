package br.pucrs.pulsepass.checkout.domain;

/** Tentativa de pagar depois de {@code expiraEm} da reserva. */
public class PrazoEsgotadoException extends RuntimeException {

  public PrazoEsgotadoException() {
    super("Sua reserva expirou");
  }
}
