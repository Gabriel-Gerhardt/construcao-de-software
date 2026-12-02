package br.pucrs.pulsepass.checkout;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.pucrs.pulsepass.checkout.application.CancelarEExpirar;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Fluxo do checkout com PostgreSQL e Kafka reais (Testcontainers) e o Inventário, o gateway e o
 * Keycloak simulados por WireMock. Cobre Idempotency-Key (US22), Outbox (US23), recusa (US24) e
 * pagamento tardio (ADR-003).
 */
@SpringBootTest(
    properties = {
      "pulsepass.security.jwk-set-uri=http://localhost:1/certs",
      "pulsepass.reconciliacao.intervalo-ms=3600000",
      "spring.kafka.admin.auto-create=true",
      "pulsepass.gateway.api-key=teste",
      "pulsepass.service-account.client-secret=teste"
    })
@AutoConfigureMockMvc
@Testcontainers
class CheckoutFluxoIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.4-alpine");

  @Container @ServiceConnection
  static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

  static WireMockServer vizinhos =
      new WireMockServer(WireMockConfiguration.options().dynamicPort());

  static {
    vizinhos.start();
  }

  @DynamicPropertySource
  static void urls(DynamicPropertyRegistry r) {
    r.add("pulsepass.inventario.url", vizinhos::baseUrl);
    r.add("pulsepass.gateway.url", vizinhos::baseUrl);
    r.add("pulsepass.service-account.token-uri", () -> vizinhos.baseUrl() + "/token");
  }

  @AfterAll
  static void parar() {
    vizinhos.stop();
  }

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired JdbcClient jdbc;
  @Autowired CancelarEExpirar expiracao;

  UUID comprador = UUID.randomUUID();
  UUID eventoId = UUID.randomUUID();

  @BeforeEach
  void stubs() {
    vizinhos.resetAll();
    vizinhos.stubFor(
        WireMock.post("/token")
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"access_token\":\"t\",\"expires_in\":300}")));
    vizinhos.stubFor(
        WireMock.post("/internal/reservas")
            .willReturn(
                aResponse()
                    .withStatus(201)
                    .withHeader("Content-Type", "application/json")
                    .withBody(
                        "{\"id\":\""
                            + UUID.randomUUID()
                            + "\",\"expiraEm\":\""
                            + Instant.now().plusSeconds(600)
                            + "\",\"itens\":[{\"assentoId\":\""
                            + UUID.randomUUID()
                            + "\",\"loteId\":\""
                            + UUID.randomUUID()
                            + "\",\"precoCentavos\":15000,\"descricao\":\"Pista A-12\"}]}")));
    vizinhos.stubFor(
        WireMock.post(urlPathMatching("/internal/reservas/.*/confirmacao"))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{}")));
    vizinhos.stubFor(WireMock.post("/autorizacoes").willReturn(estado("AUTORIZADO")));
    vizinhos.stubFor(
        WireMock.post(urlPathMatching("/autorizacoes/.*/captura")).willReturn(estado("CAPTURADO")));
    vizinhos.stubFor(
        WireMock.post(urlPathMatching("/autorizacoes/.*/cancelamento"))
            .willReturn(estado("CANCELADO")));
  }

  @Test
  void idempotencyKeyECaminhoFelizAtePagoComOutbox() throws Exception {
    String corpo =
        "{\"eventoId\":\"" + eventoId + "\",\"assentos\":[\"" + UUID.randomUUID() + "\"]}";
    // Sem chave: 400
    mvc.perform(
            post("/pedidos").with(cliente()).contentType(MediaType.APPLICATION_JSON).content(corpo))
        .andExpect(status().isBadRequest());

    String k1 = UUID.randomUUID().toString();
    String resposta =
        mvc.perform(
                post("/pedidos")
                    .with(cliente())
                    .header("Idempotency-Key", k1)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(corpo))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.estado").value("RESERVADO"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String pedidoId = mapper.readTree(resposta).get("id").asText();

    // Mesma chave e corpo: mesma resposta, sem nova reserva
    mvc.perform(
            post("/pedidos")
                .with(cliente())
                .header("Idempotency-Key", k1)
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo))
        .andExpect(status().isCreated())
        .andExpect(header().string("Idempotent-Replayed", "true"))
        .andExpect(jsonPath("$.id").value(pedidoId));
    vizinhos.verify(1, postRequestedFor(urlEqualTo("/internal/reservas")));

    // Mesma chave, corpo diferente: 422
    mvc.perform(
            post("/pedidos")
                .with(cliente())
                .header("Idempotency-Key", k1)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"eventoId\":\""
                        + eventoId
                        + "\",\"assentos\":[\""
                        + UUID.randomUUID()
                        + "\"]}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.codigo").value("CHAVE_REUTILIZADA_COM_OUTRO_CORPO"));

    // Pagamento com clique duplo: o gateway é chamado uma única vez
    String k2 = UUID.randomUUID().toString();
    for (int i = 0; i < 2; i++) {
      mvc.perform(
              post("/pedidos/" + pedidoId + "/pagamento")
                  .with(cliente())
                  .header("Idempotency-Key", k2)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"cartaoFinal\":\"4242\"}"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.estado").value("PAGO"));
    }
    vizinhos.verify(1, postRequestedFor(urlEqualTo("/autorizacoes")));
    vizinhos.verify(
        1,
        postRequestedFor(urlEqualTo("/autorizacoes"))
            .withHeader("Idempotency-Key", equalTo(pagamentoId(pedidoId))));

    // Outbox: PagamentoConfirmado gravado e publicado no Kafka pelo relay
    assertThat(
            jdbc.sql(
                    "SELECT count(*) FROM outbox WHERE tipo = 'PagamentoConfirmado' "
                        + "AND chave = :p")
                .param("p", pedidoId)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(
            () ->
                assertThat(
                        jdbc.sql("SELECT count(*) FROM outbox WHERE publicado_em IS NULL")
                            .query(Integer.class)
                            .single())
                    .isZero());

    // ReservaExpirada tardia sobre pedido Pago é ignorada (US21)
    expiracao.aplicarExpiracao(UUID.fromString(pedidoId));
    mvc.perform(get("/pedidos/" + pedidoId).with(cliente()))
        .andExpect(jsonPath("$.estado").value("PAGO"));

    // Outro comprador não vê o pedido (RNF20)
    mvc.perform(
            get("/pedidos/" + pedidoId)
                .with(
                    jwt()
                        .jwt(j -> j.subject(UUID.randomUUID().toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"))))
        .andExpect(status().isForbidden());
  }

  @Test
  void recusaVoltaParaReservadoEPermiteNovaTentativa() throws Exception {
    String pedidoId = criarPedido();
    vizinhos.stubFor(WireMock.post("/autorizacoes").willReturn(estado("RECUSADO")));
    mvc.perform(
            post("/pedidos/" + pedidoId + "/pagamento")
                .with(cliente())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cartaoFinal\":\"0002\"}"))
        .andExpect(status().isPaymentRequired())
        .andExpect(jsonPath("$.codigo").value("PAGAMENTO_RECUSADO"));
    mvc.perform(get("/pedidos/" + pedidoId).with(cliente()))
        .andExpect(jsonPath("$.estado").value("RESERVADO"))
        .andExpect(jsonPath("$.ultimoPagamento").value("RECUSADO"));

    vizinhos.stubFor(WireMock.post("/autorizacoes").willReturn(estado("AUTORIZADO")));
    mvc.perform(
            post("/pedidos/" + pedidoId + "/pagamento")
                .with(cliente())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cartaoFinal\":\"4242\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.estado").value("PAGO"));
  }

  @Test
  void pagamentoTardioCancelaAutorizacaoEExpiraPedido() throws Exception {
    String pedidoId = criarPedido();
    vizinhos.stubFor(
        WireMock.post(urlPathMatching("/internal/reservas/.*/confirmacao"))
            .willReturn(
                aResponse()
                    .withStatus(409)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"codigo\":\"RESERVA_EXPIRADA\"}")));
    mvc.perform(
            post("/pedidos/" + pedidoId + "/pagamento")
                .with(cliente())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"cartaoFinal\":\"4242\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("RESERVA_EXPIRADA"));
    mvc.perform(get("/pedidos/" + pedidoId).with(cliente()))
        .andExpect(jsonPath("$.estado").value("EXPIRADO"))
        .andExpect(jsonPath("$.motivoExpiracao").value("PAGAMENTO_TARDIO"));
    vizinhos.verify(1, postRequestedFor(urlPathMatching("/autorizacoes/.*/cancelamento")));
    assertThat(
            jdbc.sql(
                    "SELECT count(*) FROM outbox WHERE tipo = 'EstornoSolicitado' "
                        + "AND chave = :p")
                .param("p", pedidoId)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void assentoIndisponivelExpiraPedidoComFalhaDeReserva() throws Exception {
    vizinhos.stubFor(
        WireMock.post("/internal/reservas")
            .willReturn(
                aResponse()
                    .withStatus(409)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"codigo\":\"ASSENTO_INDISPONIVEL\"}")));
    mvc.perform(
            post("/pedidos")
                .with(cliente())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"eventoId\":\""
                        + eventoId
                        + "\",\"assentos\":[\""
                        + UUID.randomUUID()
                        + "\"]}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.codigo").value("ASSENTO_INDISPONIVEL"));
    assertThat(
            jdbc.sql("SELECT motivo_expiracao FROM pedido WHERE comprador_id = :c")
                .param("c", comprador)
                .query(String.class)
                .single())
        .isEqualTo("FALHA_RESERVA");
  }

  @Test
  void cancelamentoDevolveAssentos() throws Exception {
    String pedidoId = criarPedido();
    vizinhos.stubFor(
        WireMock.post(urlPathMatching("/internal/reservas/.*/liberacao"))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{}")));
    mvc.perform(
            post("/pedidos/" + pedidoId + "/cancelamento")
                .with(cliente())
                .header("Idempotency-Key", UUID.randomUUID().toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.estado").value("EXPIRADO"))
        .andExpect(jsonPath("$.motivoExpiracao").value("CANCELADO_USUARIO"));
    vizinhos.verify(1, postRequestedFor(urlPathMatching("/internal/reservas/.*/liberacao")));
  }

  private String criarPedido() throws Exception {
    String r =
        mvc.perform(
                post("/pedidos")
                    .with(cliente())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"eventoId\":\""
                            + eventoId
                            + "\",\"assentos\":[\""
                            + UUID.randomUUID()
                            + "\"]}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode n = mapper.readTree(r);
    return n.get("id").asText();
  }

  private String pagamentoId(String pedidoId) {
    return jdbc.sql("SELECT id::text FROM pagamento WHERE pedido_id = :p::uuid")
        .param("p", pedidoId)
        .query(String.class)
        .single();
  }

  private JwtRequestPostProcessor cliente() {
    return jwt()
        .jwt(
            j ->
                j.subject(comprador.toString())
                    .claim("name", "Ana Compradora")
                    .claim("email", "ana@pulsepass.local"))
        .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"));
  }

  private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder estado(String e) {
    return aResponse()
        .withHeader("Content-Type", "application/json")
        .withBody("{\"estado\":\"" + e + "\",\"referencia\":\"SIM-TESTE\"}");
  }
}
