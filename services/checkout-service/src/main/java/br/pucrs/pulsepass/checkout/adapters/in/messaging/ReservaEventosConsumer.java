package br.pucrs.pulsepass.checkout.adapters.in.messaging;

import br.pucrs.pulsepass.checkout.application.CancelarEExpirar;
import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.commons.outbox.InboxGuard;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Grupo {@code chk-reservas}: {@code ReservaExpirada} leva o pedido não pago a Expirado (US19). A
 * Inbox é gravada em transação própria antes do efeito; o efeito é uma transição guardada por
 * estado e versão, portanto reaplicá-lo é inofensivo.
 */
@Component
public class ReservaEventosConsumer {

  static final String GRUPO = "chk-reservas";

  private final EnvelopeParser parser;
  private final InboxGuard inbox;
  private final CancelarEExpirar expirar;
  private final TransactionTemplate tx;

  public ReservaEventosConsumer(
      EnvelopeParser parser,
      InboxGuard inbox,
      CancelarEExpirar expirar,
      org.springframework.transaction.PlatformTransactionManager txm) {
    this.parser = parser;
    this.inbox = inbox;
    this.expirar = expirar;
    this.tx = new TransactionTemplate(txm);
  }

  @KafkaListener(topics = Topicos.INVENTARIO_RESERVAS, groupId = GRUPO)
  public void consumir(String mensagem) {
    EventEnvelope ev = parser.ler(mensagem);
    if (!"ReservaExpirada".equals(ev.tipo())) {
      return;
    }
    // Efeito primeiro (idempotente por estado); depois marca a Inbox. Se cair no meio, a releitura
    // reaplica a transição guardada, que vira no-op.
    expirar.aplicarExpiracao(ev.uuid("pedidoId"));
    tx.executeWithoutResult(s -> inbox.primeiraVez(GRUPO, ev.eventId()));
  }
}
