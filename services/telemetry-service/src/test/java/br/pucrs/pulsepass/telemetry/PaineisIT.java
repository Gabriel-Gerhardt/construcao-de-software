package br.pucrs.pulsepass.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.pucrs.pulsepass.commons.events.Topicos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Funil ponta a ponta com PostgreSQL e Kafka reais: navegação por HTTP, eventos de domínio no Kafka
 * (um deles duplicado) e painéis com RBAC (US34, US35, US36).
 */
@SpringBootTest(
    properties = {
      "pulsepass.security.jwk-set-uri=http://localhost:1/certs",
      "spring.kafka.admin.auto-create=true"
    })
@AutoConfigureMockMvc
@Testcontainers
class PaineisIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.4-alpine");

  @Container @ServiceConnection
  static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

  @Autowired MockMvc mvc;
  @Autowired KafkaTemplate<String, String> kafkaTemplate;
  @Autowired ObjectMapper mapper;

  final UUID evento = UUID.randomUUID();
  final UUID organizador = UUID.randomUUID();
  final UUID lote = UUID.randomUUID();

  @Test
  void funilEVendasPorLote() throws Exception {
    publicar(
        Topicos.INVENTARIO_CATALOGO,
        "EventoPublicado",
        Map.of(
            "eventoId",
            evento.toString(),
            "organizadorId",
            organizador.toString(),
            "nome",
            "Show X",
            "inicio",
            "2027-03-01T22:00:00Z",
            "capacidade",
            100,
            "lotes",
            List.of(
                Map.of(
                    "loteId",
                    lote.toString(),
                    "nome",
                    "Pista - 1º lote",
                    "quantidade",
                    50,
                    "precoCentavos",
                    15000))),
        UUID.randomUUID());

    // 4 visualizações e 1 início de checkout pela API pública (sem login)
    String lote4 =
        mapper.writeValueAsString(
            Map.of(
                "sessaoAnonima",
                UUID.randomUUID().toString(),
                "eventos",
                List.of(
                    nav("EventoVisualizado"),
                    nav("EventoVisualizado"),
                    nav("EventoVisualizado"),
                    nav("EventoVisualizado"),
                    nav("CheckoutIniciado"))));
    mvc.perform(post("/telemetria/eventos").contentType(MediaType.APPLICATION_JSON).content(lote4))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.aceitos").value(5));
    mvc.perform(
            post("/telemetria/eventos")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"sessaoAnonima\":\""
                        + UUID.randomUUID()
                        + "\",\"eventos\":[{\"tipo\":\"PagamentoConfirmado\",\"eventoId\":\""
                        + evento
                        + "\"}]}"))
        .andExpect(status().isUnprocessableEntity());

    publicar(
        Topicos.INVENTARIO_RESERVAS,
        "ReservaCriada",
        Map.of("eventoId", evento.toString()),
        UUID.randomUUID());
    publicar(
        Topicos.INVENTARIO_RESERVAS,
        "ReservaCriada",
        Map.of("eventoId", evento.toString()),
        UUID.randomUUID());
    publicar(
        Topicos.INVENTARIO_RESERVAS,
        "ReservaExpirada",
        Map.of("eventoId", evento.toString()),
        UUID.randomUUID());
    Map<String, Object> pago = new LinkedHashMap<>();
    pago.put("eventoId", evento.toString());
    pago.put("totalCentavos", 30000);
    pago.put(
        "itens",
        List.of(
            Map.of("loteId", lote.toString(), "precoCentavos", 15000),
            Map.of("loteId", lote.toString(), "precoCentavos", 15000)));
    UUID idPago = UUID.randomUUID();
    publicar(Topicos.CHECKOUT_PEDIDOS, "PagamentoConfirmado", pago, idPago);
    publicar(Topicos.CHECKOUT_PEDIDOS, "PagamentoConfirmado", pago, idPago); // duplicata

    await()
        .atMost(Duration.ofSeconds(60))
        .untilAsserted(
            () -> {
              JsonNode p = painel(organizador, "ORGANIZADOR");
              assertThat(p.at("/totais/visualizacoes").asLong()).isEqualTo(4);
              assertThat(p.at("/totais/checkouts").asLong()).isEqualTo(1);
              assertThat(p.at("/totais/reservas").asLong()).isEqualTo(2);
              assertThat(p.at("/totais/expirados").asLong()).isEqualTo(1);
              assertThat(p.at("/totais/pagos").asLong()).isEqualTo(1); // duplicata ignorada
            });
    JsonNode p = painel(organizador, "ORGANIZADOR");
    assertThat(p.at("/totais/ingressos").asLong()).isEqualTo(2);
    assertThat(p.at("/totais/receitaCentavos").asLong()).isEqualTo(30000);
    assertThat(p.at("/funil/taxaReserva").asDouble()).isEqualTo(50.0);
    assertThat(p.at("/funil/taxaPagamento").asDouble()).isEqualTo(50.0);
    assertThat(p.at("/funil/ocupacao").asDouble()).isEqualTo(2.0);
    assertThat(p.at("/lotes/0/nome").asText()).isEqualTo("Pista - 1º lote");
    assertThat(p.at("/lotes/0/vendidos").asLong()).isEqualTo(2);

    // Outro organizador não vê; cliente não acessa; admin vê o painel da plataforma
    mvc.perform(
            get("/organizador/eventos/" + evento + "/painel")
                .with(usuario(UUID.randomUUID(), "ORGANIZADOR")))
        .andExpect(status().isNotFound());
    mvc.perform(
            get("/organizador/eventos/" + evento + "/painel")
                .with(usuario(UUID.randomUUID(), "CLIENTE")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/admin/painel").with(usuario(UUID.randomUUID(), "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.negocio.totais.pagos").value(1))
        .andExpect(jsonPath("$.negocio.reservasEmAberto").value(0))
        .andExpect(jsonPath("$.grafanaUrl").isNotEmpty());
    mvc.perform(get("/organizador/painel").with(usuario(organizador, "ORGANIZADOR")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].evento.nome").value("Show X"));
  }

  private Map<String, String> nav(String tipo) {
    return Map.of("tipo", tipo, "eventoId", evento.toString());
  }

  private JsonNode painel(UUID id, String papel) throws Exception {
    return mapper.readTree(
        mvc.perform(get("/organizador/eventos/" + evento + "/painel").with(usuario(id, papel)))
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  private void publicar(String topico, String tipo, Map<String, Object> dados, UUID eventId)
      throws Exception {
    Map<String, Object> env = new LinkedHashMap<>();
    env.put("eventId", eventId.toString());
    env.put("tipo", tipo);
    env.put("schemaVersion", 1);
    env.put("ocorridoEm", Instant.now().toString());
    env.put("produtor", "teste");
    env.put("agregadoId", evento.toString());
    env.put("agregadoVersao", 1);
    env.put("dados", dados);
    kafkaTemplate.send(topico, evento.toString(), mapper.writeValueAsString(env)).get();
  }

  private static RequestPostProcessor usuario(UUID id, String papel) {
    return jwt()
        .jwt(j -> j.subject(id.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_" + papel));
  }
}
