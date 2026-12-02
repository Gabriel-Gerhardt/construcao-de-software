package br.pucrs.pulsepass.commons.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.commons.kafka.EventoInvalidoException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EventsTest {

  private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

  @Test
  void uuidV7TemVersao7EGuardaOInstante() {
    Clock clock = Clock.fixed(Instant.parse("2026-11-04T23:09:58.412Z"), ZoneOffset.UTC);
    UUID id = UuidV7.gerar(clock);
    assertThat(id.version()).isEqualTo(7);
    assertThat(id.variant()).isEqualTo(2);
    assertThat(UuidV7.timestampMillis(id)).isEqualTo(clock.millis());
  }

  @Test
  void uuidV7EhOrdenavelNoTempo() {
    UUID a = UuidV7.gerar(Clock.fixed(Instant.ofEpochMilli(1000), ZoneOffset.UTC));
    UUID b = UuidV7.gerar(Clock.fixed(Instant.ofEpochMilli(2000), ZoneOffset.UTC));
    assertThat(a.toString().compareTo(b.toString())).isNegative();
  }

  @Test
  void timestampDeUuidQueNaoEhV7Falha() {
    assertThatThrownBy(() -> UuidV7.timestampMillis(UUID.randomUUID()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void envelopeExigeCamposObrigatorios() {
    assertThatThrownBy(() -> envelope(null, "X", 1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> envelope(UUID.randomUUID(), " ", 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> envelope(UUID.randomUUID(), "X", 0))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void envelopeLeCamposDosDados() {
    UUID pedido = UUID.randomUUID();
    Map<String, Object> dados = new HashMap<>();
    dados.put("pedidoId", pedido.toString());
    dados.put("vazio", "");
    EventEnvelope env =
        new EventEnvelope(
            UUID.randomUUID(),
            "T",
            1,
            Instant.now(),
            "p",
            pedido,
            1,
            pedido,
            null,
            null,
            mapper.valueToTree(dados));
    assertThat(env.uuid("pedidoId")).isEqualTo(pedido);
    assertThat(env.uuidOuNulo("vazio")).isNull();
    assertThat(env.uuidOuNulo("inexistente")).isNull();
    assertThatThrownBy(() -> env.texto("inexistente")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void parserIgnoraCamposDesconhecidosERejeitaMalformados() {
    EnvelopeParser parser = new EnvelopeParser(mapper);
    String json =
        "{\"eventId\":\"0193f6a2-6b1e-7c11-9a4e-5d2f8e7a1b30\",\"tipo\":\"X\",\"schemaVersion\":1,"
            + "\"campoNovo\":42,\"dados\":{}}";
    assertThat(parser.ler(json).tipo()).isEqualTo("X");
    assertThatThrownBy(() -> parser.ler("{nao json")).isInstanceOf(EventoInvalidoException.class);
    assertThatThrownBy(() -> parser.ler("{\"tipo\":\"X\",\"schemaVersion\":1}"))
        .isInstanceOf(EventoInvalidoException.class);
  }

  @Test
  void domainEventValidaECopiaDados() {
    Map<String, Object> dados = new HashMap<>();
    dados.put("a", 1);
    DomainEvent ev =
        new DomainEvent(Topicos.CHECKOUT_PEDIDOS, "k", "T", UUID.randomUUID(), 1, null, dados);
    dados.put("b", 2);
    assertThat(ev.dados()).containsOnlyKeys("a");
    assertThat(new DomainEvent("t", "k", "T", null, 0, null, null).dados()).isEmpty();
    assertThatThrownBy(() -> new DomainEvent("", "k", "T", null, 0, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DomainEvent("t", "", "T", null, 0, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DomainEvent("t", "k", null, null, 0, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(Topicos.dlq(Topicos.INGRESSOS)).isEqualTo("ingressos.v1.dlq");
  }

  private EventEnvelope envelope(UUID id, String tipo, int versao) {
    return new EventEnvelope(id, tipo, versao, Instant.now(), "p", null, 0, null, null, null, null);
  }
}
