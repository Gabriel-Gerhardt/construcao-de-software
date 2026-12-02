package br.pucrs.pulsepass.commons.kafka;

import br.pucrs.pulsepass.commons.events.EventEnvelope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Converte o valor JSON de uma mensagem Kafka em {@link EventEnvelope}. Campos desconhecidos são
 * ignorados (evolução compatível de esquema, documento 3, seção 3.3.1).
 */
public class EnvelopeParser {

  private final ObjectMapper mapper;

  public EnvelopeParser(ObjectMapper mapper) {
    this.mapper = mapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
  }

  public EventEnvelope ler(String json) {
    try {
      return mapper.readValue(json, EventEnvelope.class);
    } catch (JsonProcessingException | IllegalArgumentException e) {
      throw new EventoInvalidoException("Mensagem malformada: " + e.getMessage(), e);
    }
  }
}
