package br.pucrs.pulsepass.realtime.adapters.in.messaging;

import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.realtime.domain.Notificacoes;
import br.pucrs.pulsepass.realtime.domain.Notificacoes.MudancaAssentos;
import com.fasterxml.jackson.databind.JsonNode;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * Cada réplica tem o próprio grupo ({@code rt-<instancia>}) e lê do fim do tópico: todas recebem
 * tudo e cada uma entrega aos clientes conectados a ela. Mensagem perdida numa queda não é grave: a
 * tela recarrega o estado pela API ao reconectar (documento 3, seção 3.9).
 */
@Component
public class RealtimeConsumer {

  private final EnvelopeParser parser;
  private final SimpMessagingTemplate ws;
  private final MeterRegistry metricas;

  public RealtimeConsumer(EnvelopeParser parser, SimpMessagingTemplate ws, MeterRegistry metricas) {
    this.parser = parser;
    this.ws = ws;
    this.metricas = metricas;
  }

  @KafkaListener(
      groupId = "rt-${pulsepass.instancia}",
      topics = {Topicos.INVENTARIO_RESERVAS, Topicos.CHECKOUT_PEDIDOS, Topicos.INGRESSOS},
      properties = {"auto.offset.reset=latest"})
  public void consumir(String mensagem) {
    EventEnvelope ev = parser.ler(mensagem);
    JsonNode d = ev.dados();
    Notificacoes.estadoApos(ev.tipo())
        .ifPresent(
            estado -> {
              List<String> assentos = new ArrayList<>();
              d.path("assentos").forEach(a -> assentos.add(a.asText()));
              String eventoId = ev.texto("eventoId");
              ws.convertAndSend(
                  "/topic/eventos/" + eventoId + "/assentos",
                  new MudancaAssentos(eventoId, assentos, estado));
              metricas.counter("ws_mensagens_total", "canal", "assentos").increment();
            });
    if (Notificacoes.avisaComprador(ev.tipo()) && d.hasNonNull("compradorId")) {
      Map<String, Object> msg = new LinkedHashMap<>();
      msg.put("tipo", ev.tipo());
      msg.put("pedidoId", d.path("pedidoId").asText());
      msg.put("estado", d.path("estado").asText(null));
      msg.put("motivo", d.path("motivo").asText(null));
      ws.convertAndSendToUser(d.get("compradorId").asText(), "/queue/pedidos", msg);
      metricas.counter("ws_mensagens_total", "canal", "pedidos").increment();
    }
    if (Notificacoes.avisaTitular(ev.tipo()) && d.hasNonNull("titularId")) {
      ws.convertAndSendToUser(
          d.get("titularId").asText(),
          "/queue/pedidos",
          Map.of(
              "tipo",
              ev.tipo(),
              "pedidoId",
              d.path("pedidoId").asText(),
              "ingressoId",
              d.path("ingressoId").asText()));
      metricas.counter("ws_mensagens_total", "canal", "ingressos").increment();
    }
  }
}
