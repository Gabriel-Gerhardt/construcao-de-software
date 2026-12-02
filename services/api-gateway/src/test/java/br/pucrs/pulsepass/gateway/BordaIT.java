package br.pucrs.pulsepass.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Borda com Redis real (Testcontainers): rotas públicas e protegidas, JWT RS256 validado pelo JWKS,
 * revogação de sessão e limite de taxa (429). Os serviços de trás são simulados por WireMock.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"LIMITE_PEDIDOS_POR_SEGUNDO=1", "LIMITE_PEDIDOS_RAJADA=3"})
@Testcontainers
class BordaIT {

  @Container
  @ServiceConnection(name = "redis")
  static GenericContainer<?> redis =
      new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

  static WireMockServer fundo = new WireMockServer(WireMockConfiguration.options().dynamicPort());
  static RSAKey chave;

  static {
    fundo.start();
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    for (String s :
        List.of(
            "IAM_URL",
            "TELEMETRY_URL",
            "INVENTORY_URL",
            "CHECKOUT_URL",
            "TICKET_URL",
            "REALTIME_URL")) {
      r.add(s, fundo::baseUrl);
    }
    r.add("pulsepass.security.jwk-set-uri", () -> fundo.baseUrl() + "/certs");
    r.add("pulsepass.security.issuer", () -> "http://kc/realms/pulsepass");
  }

  @BeforeAll
  static void preparar() throws Exception {
    chave = new RSAKeyGenerator(2048).keyID("k1").generate();
    fundo.stubFor(
        WireMock.get("/certs")
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody(new JWKSet(chave.toPublicJWK()).toString())));
    fundo.stubFor(
        WireMock.any(urlMatching("/(eventos|pedidos|organizador|admin).*"))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withHeader("Content-Type", "application/json")
                    .withBody("[]")));
  }

  @AfterAll
  static void parar() {
    fundo.stop();
  }

  @Autowired WebTestClient web;
  @Autowired StringRedisTemplate redisTemplate;

  @Test
  void catalogoPublicoERotaComPrefixoRemovido() {
    web.get()
        .uri(u -> u.path("/api/eventos").queryParam("cidade", "Porto Alegre").build())
        .exchange()
        .expectStatus()
        .isOk();
    fundo.verify(getRequestedFor(urlEqualTo("/eventos?cidade=Porto%20Alegre")));
  }

  @Test
  void rotaProtegidaExigeTokenValido() throws Exception {
    web.get().uri("/api/pedidos/1").exchange().expectStatus().isUnauthorized();
    web.get()
        .uri("/api/pedidos/1")
        .header("Authorization", "Bearer abc.def.ghi")
        .exchange()
        .expectStatus()
        .isUnauthorized();
    web.get()
        .uri("/api/admin/painel")
        .header("Authorization", "Bearer " + token("s1", 0))
        .exchange()
        .expectStatus()
        .isOk();
  }

  @Test
  void sessaoRevogadaRecusadaEmSeguida() throws Exception {
    String sid = "sid-" + UUID.randomUUID();
    String t = token(sid, 0);
    web.get()
        .uri("/api/organizador/painel")
        .header("Authorization", "Bearer " + t)
        .exchange()
        .expectStatus()
        .isOk();
    redisTemplate.opsForValue().set("iam:revogado:" + sid, "1", Duration.ofMinutes(5));
    web.get()
        .uri("/api/organizador/painel")
        .header("Authorization", "Bearer " + t)
        .exchange()
        .expectStatus()
        .isUnauthorized();
  }

  @Test
  void limiteDePedidosResponde429() throws Exception {
    String t = token("s-limite", 0);
    int bloqueadas = 0;
    for (int i = 0; i < 12; i++) {
      int s =
          web.get()
              .uri("/api/pedidos/x")
              .header("Authorization", "Bearer " + t)
              .exchange()
              .returnResult(String.class)
              .getStatus()
              .value();
      if (s == 429) {
        bloqueadas++;
      }
    }
    assertThat(bloqueadas).isGreaterThan(0);
  }

  private static String token(String sid, long atrasoSegundos) throws Exception {
    Instant agora = Instant.now().minusSeconds(atrasoSegundos);
    JWTClaimsSet c =
        new JWTClaimsSet.Builder()
            .issuer("http://kc/realms/pulsepass")
            .subject(UUID.randomUUID().toString())
            .claim("sid", sid)
            .claim("realm_access", Map.of("roles", List.of("cliente", "organizador", "admin")))
            .issueTime(Date.from(agora))
            .expirationTime(Date.from(agora.plusSeconds(300)))
            .build();
    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), c);
    jwt.sign(new RSASSASigner(chave));
    return jwt.serialize();
  }
}
