package br.pucrs.pulsepass.telemetry.adapters.out.kafka;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.telemetry.application.port.Portas.PublicadorNavegacao;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Publica a navegação direto no Kafka com produtor idempotente (documento 3, seção 3.2.1). É o
 * único ponto do serviço autorizado a usar {@link KafkaTemplate} (regra ArchUnit).
 */
@Component
public class KafkaPublicadorNavegacao implements PublicadorNavegacao {

  private final KafkaTemplate<String, String> kafka;
  private final ObjectMapper mapper;
  private final Clock clock;

  public KafkaPublicadorNavegacao(
      KafkaTemplate<String, String> kafka, ObjectMapper mapper, Clock clock) {
    this.kafka = kafka;
    this.mapper = mapper;
    this.clock = clock;
  }

  @Override
  public void publicar(List<DomainEvent> eventos) {
    List<CompletableFuture<?>> envios = new ArrayList<>();
    for (DomainEvent e : eventos) {
      EventEnvelope env =
          new EventEnvelope(
              UuidV7.gerar(clock),
              e.tipo(),
              1,
              Instant.now(clock),
              "telemetry-service",
              e.agregadoId(),
              e.agregadoVersao(),
              e.correlationId(),
              null,
              null,
              mapper.valueToTree(e.dados()));
      ProducerRecord<String, String> rec = new ProducerRecord<>(e.topico(), e.chave(), json(env));
      rec.headers().add("eventId", env.eventId().toString().getBytes(StandardCharsets.UTF_8));
      rec.headers().add("tipo", e.tipo().getBytes(StandardCharsets.UTF_8));
      envios.add(kafka.send(rec));
    }
    try {
      CompletableFuture.allOf(envios.toArray(CompletableFuture[]::new)).get(5, TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrompido ao publicar navegação", ex);
    } catch (Exception ex) {
      throw new IllegalStateException("Kafka indisponível para navegação", ex);
    }
  }

  private String json(EventEnvelope env) {
    try {
      return mapper.writeValueAsString(env);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
