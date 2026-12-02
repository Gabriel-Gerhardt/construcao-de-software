package br.pucrs.pulsepass.commons.kafka;

/** Erro permanente de consumo: a mensagem vai direto para a DLQ, sem novas tentativas. */
public class EventoInvalidoException extends RuntimeException {

  public EventoInvalidoException(String mensagem, Throwable causa) {
    super(mensagem, causa);
  }

  public EventoInvalidoException(String mensagem) {
    super(mensagem);
  }
}
