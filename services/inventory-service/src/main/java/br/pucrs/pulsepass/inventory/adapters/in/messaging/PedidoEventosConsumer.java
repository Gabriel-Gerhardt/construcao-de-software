package br.pucrs.pulsepass.inventory.adapters.in.messaging;

import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.commons.outbox.InboxGuard;
import br.pucrs.pulsepass.inventory.application.GerirReserva;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grupo {@code inv-pedidos}: rede de segurança que libera a reserva quando o Checkout publica
 * {@code PedidoExpirado} (ex.: cancelamento cuja chamada síncrona falhou).
 */
@Component
public class PedidoEventosConsumer {

  static final String GRUPO = "inv-pedidos";
  private static final Logger LOG = LoggerFactory.getLogger(PedidoEventosConsumer.class);

  private final EnvelopeParser parser;
  private final InboxGuard inbox;
  private final GerirReserva reservas;

  public PedidoEventosConsumer(EnvelopeParser parser, InboxGuard inbox, GerirReserva reservas) {
    this.parser = parser;
    this.inbox = inbox;
    this.reservas = reservas;
  }

  @KafkaListener(topics = Topicos.CHECKOUT_PEDIDOS, groupId = GRUPO)
  @Transactional
  public void consumir(String mensagem) {
    EventEnvelope ev = parser.ler(mensagem);
    if (!"PedidoExpirado".equals(ev.tipo())) {
      return; // outros tipos não interessam a este grupo
    }
    if (!inbox.primeiraVez(GRUPO, ev.eventId())) {
      LOG.debug("Evento duplicado ignorado: {}", ev.eventId());
      return;
    }
    reservas.liberarPorPedido(ev.uuid("pedidoId"), ev.texto("motivo"));
  }
}
