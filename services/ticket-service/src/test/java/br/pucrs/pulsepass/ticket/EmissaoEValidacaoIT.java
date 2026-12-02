package br.pucrs.pulsepass.ticket;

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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Emissão ponta a ponta no Ticket Service com PostgreSQL, Kafka e SMTP (Mailpit) reais: consumo
 * idempotente de {@code PagamentoConfirmado} (US25), PDF com QR (US26), e-mail (US27) e validação
 * de uso único na portaria (US29).
 */
@SpringBootTest(
    properties = {
      "pulsepass.security.jwk-set-uri=http://localhost:1/certs",
      "spring.kafka.admin.auto-create=true",
      "pulsepass.pdf.intervalo-ms=200"
    })
@AutoConfigureMockMvc
@Testcontainers
class EmissaoEValidacaoIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.4-alpine");

  @Container @ServiceConnection
  static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

  @Container
  static GenericContainer<?> mailpit =
      new GenericContainer<>("axllent/mailpit:v1.21").withExposedPorts(1025, 8025);

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) throws Exception {
    r.add("spring.mail.host", mailpit::getHost);
    r.add("spring.mail.port", () -> mailpit.getMappedPort(1025));
    String dir = Files.createTempDirectory("pulsepass-pdf").toString();
    r.add("pulsepass.pdf.diretorio", () -> dir);
  }

  @Autowired MockMvc mvc;
  @Autowired KafkaTemplate<String, String> kafkaTemplate;
  @Autowired JdbcClient jdbc;
  @Autowired ObjectMapper mapper;

  final UUID evento = UUID.randomUUID();
  final UUID organizador = UUID.randomUUID();
  final UUID operador = UUID.randomUUID();
  final UUID comprador = UUID.randomUUID();
  final UUID pedido = UUID.randomUUID();

  @Test
  void pagamentoDuplicadoEmiteUmaVezEValidacaoEhDeUsoUnico() throws Exception {
    publicar(
        Topicos.INVENTARIO_CATALOGO,
        evento,
        "EventoPublicado",
        Map.of(
            "eventoId",
            evento.toString(),
            "organizadorId",
            organizador.toString(),
            "nome",
            "Festival Teste",
            "inicio",
            "2027-01-15T20:00:00Z",
            "localNome",
            "Arena",
            "cidade",
            "Porto Alegre"));
    publicar(
        Topicos.INVENTARIO_CATALOGO,
        evento,
        "OperadoresAtribuidos",
        Map.of(
            "eventoId",
            evento.toString(),
            "organizadorId",
            organizador.toString(),
            "nome",
            "Festival Teste",
            "operadores",
            List.of(Map.of("id", operador.toString(), "nome", "Op"))));

    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("pedidoId", pedido.toString());
    dados.put("compradorId", comprador.toString());
    dados.put("eventoId", evento.toString());
    dados.put("titularNome", "Ana Compradora");
    dados.put("titularEmail", "ana@pulsepass.local");
    dados.put(
        "itens",
        List.of(
            Map.of("itemPedidoId", UUID.randomUUID().toString(), "descricao", "Pista A - 1"),
            Map.of("itemPedidoId", UUID.randomUUID().toString(), "descricao", "Pista A - 2")));
    UUID eventId = UUID.randomUUID();
    // Entrega "pelo menos uma vez": o mesmo evento chega duas vezes.
    publicar(Topicos.CHECKOUT_PEDIDOS, pedido, "PagamentoConfirmado", dados, eventId);
    publicar(Topicos.CHECKOUT_PEDIDOS, pedido, "PagamentoConfirmado", dados, eventId);

    await()
        .atMost(Duration.ofSeconds(60))
        .untilAsserted(
            () ->
                assertThat(
                        jdbc.sql(
                                "SELECT count(*) FROM ingresso WHERE pedido_id = ? AND estado = 'EMITIDO'")
                            .param(pedido)
                            .query(Long.class)
                            .single())
                    .isEqualTo(2L));
    assertThat(
            jdbc.sql("SELECT count(*) FROM ingresso WHERE pedido_id = ?")
                .param(pedido)
                .query(Long.class)
                .single())
        .isEqualTo(2L);

    // Meus ingressos + PDF (US26)
    String lista =
        mvc.perform(get("/ingressos").with(cliente(comprador)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode primeiro = mapper.readTree(lista).get(0);
    String ingressoId = primeiro.get("id").asText();
    assertThat(primeiro.get("eventoNome").asText()).isEqualTo("Festival Teste");
    byte[] pdf =
        mvc.perform(get("/ingressos/" + ingressoId + "/pdf").with(cliente(comprador)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    mvc.perform(get("/ingressos/" + ingressoId + "/pdf").with(cliente(UUID.randomUUID())))
        .andExpect(status().isForbidden());

    // E-mail com o PDF chegou ao SMTP (US27)
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> assertThat(mensagensNoMailpit()).isGreaterThanOrEqualTo(2));

    // Portaria (US29): verde, depois amarelo; operador de fora recebe 403
    String qr =
        jdbc.sql("SELECT assinatura_qr FROM ingresso WHERE id = ?")
            .param(UUID.fromString(ingressoId))
            .query(String.class)
            .single();
    String corpo = mapper.writeValueAsString(Map.of("eventoId", evento.toString(), "qr", qr));
    mvc.perform(
            post("/validacoes")
                .with(operador(operador))
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.resultado").value("LIBERADO"));
    mvc.perform(
            post("/validacoes")
                .with(operador(operador))
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.resultado").value("JA_UTILIZADO"));
    mvc.perform(
            post("/validacoes")
                .with(operador(UUID.randomUUID()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo))
        .andExpect(status().isForbidden());

    // QR adulterado: vermelho
    String adulterado = qr.substring(0, qr.length() - 4) + "AAAA";
    mvc.perform(
            post("/validacoes")
                .with(operador(operador))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of("eventoId", evento.toString(), "qr", adulterado))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.resultado").value("INVALIDO"));
  }

  private void publicar(String topico, UUID agregado, String tipo, Map<String, Object> dados)
      throws Exception {
    publicar(topico, agregado, tipo, dados, UUID.randomUUID());
  }

  private void publicar(
      String topico, UUID agregado, String tipo, Map<String, Object> dados, UUID eventId)
      throws Exception {
    Map<String, Object> env = new LinkedHashMap<>();
    env.put("eventId", eventId.toString());
    env.put("tipo", tipo);
    env.put("schemaVersion", 1);
    env.put("ocorridoEm", Instant.now().toString());
    env.put("produtor", "teste");
    env.put("agregadoId", agregado.toString());
    env.put("agregadoVersao", 1);
    env.put("correlationId", agregado.toString());
    env.put("dados", dados);
    kafkaTemplate.send(topico, agregado.toString(), mapper.writeValueAsString(env)).get();
  }

  private int mensagensNoMailpit() throws Exception {
    HttpResponse<String> r =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(
                        URI.create(
                            "http://"
                                + mailpit.getHost()
                                + ":"
                                + mailpit.getMappedPort(8025)
                                + "/api/v1/messages"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    return mapper.readTree(r.body()).path("total").asInt();
  }

  private static JwtRequestPostProcessor cliente(UUID id) {
    return jwt()
        .jwt(j -> j.subject(id.toString()).claim("name", "Ana"))
        .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"));
  }

  private static JwtRequestPostProcessor operador(UUID id) {
    return jwt()
        .jwt(j -> j.subject(id.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_OPERADOR"));
  }
}
