package br.pucrs.pulsepass.commons.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/**
 * Envelope comum de todos os eventos de domínio publicados no Kafka (ADR-005, documento 3, seção
 * 3.3). O consumidor deduplica por {@code eventId} e descarta versões antigas do agregado por
 * {@code agregadoVersao}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventEnvelope(
    UUID eventId,
    String tipo,
    int schemaVersion,
    Instant ocorridoEm,
    String produtor,
    UUID agregadoId,
    long agregadoVersao,
    UUID correlationId,
    UUID causationId,
    String traceparent,
    JsonNode dados) {

  public EventEnvelope {
    if (eventId == null) {
      throw new IllegalArgumentException("eventId é obrigatório");
    }
    if (tipo == null || tipo.isBlank()) {
      throw new IllegalArgumentException("tipo é obrigatório");
    }
    if (schemaVersion < 1) {
      throw new IllegalArgumentException("schemaVersion deve ser >= 1");
    }
  }

  /** Lê um campo texto obrigatório de {@code dados}. */
  public String texto(String campo) {
    JsonNode n = dados == null ? null : dados.get(campo);
    if (n == null || n.isNull()) {
      throw new IllegalArgumentException("Campo ausente no evento " + tipo + ": " + campo);
    }
    return n.asText();
  }

  /** Lê um UUID obrigatório de {@code dados}. */
  public UUID uuid(String campo) {
    return UUID.fromString(texto(campo));
  }

  /** Lê um UUID opcional de {@code dados}. */
  public UUID uuidOuNulo(String campo) {
    JsonNode n = dados == null ? null : dados.get(campo);
    return n == null || n.isNull() || n.asText().isBlank() ? null : UUID.fromString(n.asText());
  }
}
