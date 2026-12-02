package br.pucrs.pulsepass.iam;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import jakarta.servlet.http.Cookie;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * BFF de autenticação e governança de contas com PostgreSQL, Redis e Kafka reais (Testcontainers).
 * O Keycloak é simulado por WireMock, que emite JWTs RS256 de verdade e publica o JWKS: o IAM
 * valida assinatura e emissor como faria com o Keycloak (ADR-004, RNF19, RNF21).
 */
@SpringBootTest(
    properties = {
      "spring.kafka.admin.auto-create=true",
      "pulsepass.keycloak.client-secret=teste",
      "pulsepass.iam.chave-sessao="
    })
@AutoConfigureMockMvc
@Testcontainers
class BffEContasIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.4-alpine");

  @Container @ServiceConnection
  static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

  @Container
  @ServiceConnection(name = "redis")
  static GenericContainer<?> redis =
      new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

  static WireMockServer keycloak =
      new WireMockServer(WireMockConfiguration.options().dynamicPort());
  static RSAKey chave;
  static final UUID USUARIO = UUID.randomUUID();
  static final String SID = "sid-" + UUID.randomUUID();

  static {
    keycloak.start();
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("pulsepass.keycloak.url-interna", keycloak::baseUrl);
    r.add("pulsepass.keycloak.url-publica", keycloak::baseUrl);
    r.add(
        "pulsepass.security.jwk-set-uri",
        () -> keycloak.baseUrl() + "/realms/pulsepass/protocol/openid-connect/certs");
    r.add("pulsepass.security.issuer", () -> keycloak.baseUrl() + "/realms/pulsepass");
  }

  @Autowired MockMvc mvc;
  @Autowired StringRedisTemplate redisTemplate;
  @Autowired JdbcClient jdbc;
  @Autowired ObjectMapper mapper;

  @AfterAll
  static void pararKeycloak() {
    keycloak.stop();
  }

  @BeforeAll
  static void keycloakSimulado() throws Exception {
    chave = new RSAKeyGenerator(2048).keyID("k1").generate();
    String oidc = "/realms/pulsepass/protocol/openid-connect";
    keycloak.stubFor(
        WireMock.get(oidc + "/certs")
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody(new JWKSet(chave.toPublicJWK()).toString())));
    keycloak.stubFor(
        WireMock.post(oidc + "/token")
            .withRequestBody(containing("grant_type=authorization_code"))
            .willReturn(tokens("rt-1")));
    for (int i = 1; i <= 3; i++) {
      keycloak.stubFor(
          WireMock.post(oidc + "/token")
              .withRequestBody(containing("refresh_token=rt-" + i))
              .willReturn(tokens("rt-" + (i + 1))));
    }
    keycloak.stubFor(
        WireMock.post(oidc + "/token")
            .withRequestBody(containing("grant_type=client_credentials"))
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"access_token\":\"admin-token\",\"expires_in\":300}")));
    keycloak.stubFor(WireMock.post(oidc + "/logout").willReturn(aResponse().withStatus(204)));
    keycloak.stubFor(
        WireMock.get("/admin/realms/pulsepass/roles/organizador")
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"id\":\"role-org\",\"name\":\"organizador\"}")));
    keycloak.stubFor(
        WireMock.post(urlMatching("/admin/realms/pulsepass/users/.*/role-mappings/realm"))
            .willReturn(aResponse().withStatus(204)));
  }

  static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder tokens(String refresh)
      throws Exception {
    Instant agora = Instant.now();
    JWTClaimsSet c =
        new JWTClaimsSet.Builder()
            .issuer(keycloak.baseUrl() + "/realms/pulsepass")
            .subject(USUARIO.toString())
            .claim("sid", SID)
            .claim("name", "Ana Compradora")
            .claim("email", "ana@pulsepass.local")
            .claim("realm_access", Map.of("roles", List.of("cliente", "offline_access")))
            .issueTime(Date.from(agora))
            .expirationTime(Date.from(agora.plus(Duration.ofHours(2))))
            .build();
    SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), c);
    jwt.sign(new RSASSASigner(chave));
    return aResponse()
        .withHeader("Content-Type", "application/json")
        .withBody(
            "{\"access_token\":\""
                + jwt.serialize()
                + "\",\"expires_in\":300,\"refresh_token\":\""
                + refresh
                + "\"}");
  }

  @Test
  void loginRotacaoReusoELogout() throws Exception {
    // 1) Login: PKCE S256 e state de uso único
    String local =
        mvc.perform(get("/auth/login").param("destino", "/eventos"))
            .andExpect(status().isFound())
            .andReturn()
            .getResponse()
            .getHeader("Location");
    assertThat(local)
        .contains("code_challenge_method=S256")
        .contains("code_challenge=")
        .contains("redirect_uri=");
    String state = local.replaceAll(".*[?&]state=([^&]+).*", "$1");
    MvcResult cb =
        mvc.perform(get("/auth/callback").param("code", "abc").param("state", state))
            .andExpect(status().isFound())
            .andReturn();
    assertThat(cb.getResponse().getHeader("Location")).isEqualTo("/eventos");
    String setCookie = cb.getResponse().getHeader("Set-Cookie");
    assertThat(setCookie).contains("HttpOnly").contains("SameSite=Strict").contains("Path=/auth");
    String c1 = cookie(cb);
    // state reutilizado não loga
    mvc.perform(get("/auth/callback").param("code", "abc").param("state", state))
        .andExpect(status().isFound())
        .andExpect(
            r -> assertThat(r.getResponse().getHeader("Location")).isEqualTo("/?erroLogin=1"));

    // O refresh do Keycloak está cifrado no Redis
    String guardado = redisTemplate.opsForValue().get("iam:sessao:" + c1);
    assertThat(guardado).isNotNull().doesNotContain("rt-1");

    // 2) Sem o cabeçalho anti-CSRF: 403
    mvc.perform(post("/auth/refresh").cookie(new Cookie("PP_SESSAO", c1)))
        .andExpect(status().isForbidden());

    // 3) Rotação: novo identificador, access token e usuário com papéis
    MvcResult r1 =
        refresh(c1)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.usuario.papeis[0]").value("CLIENTE"))
            .andExpect(jsonPath("$.refreshToken").doesNotExist())
            .andReturn();
    String c2 = cookie(r1);
    assertThat(c2).isNotEqualTo(c1);
    assertThat(redisTemplate.hasKey("iam:sessao:" + c1)).isFalse();

    // 4) Corrida entre abas (dentro da tolerância): 401 sem revogar a família
    refresh(c1).andExpect(status().isUnauthorized());
    String c3 = cookie(refresh(c2).andExpect(status().isOk()).andReturn());

    // 5) Reuso real (fora da tolerância): revoga a família inteira e o sid
    envelhecerUso(c2);
    refresh(c2).andExpect(status().isUnauthorized());
    refresh(c3).andExpect(status().isUnauthorized());
    assertThat(redisTemplate.hasKey("iam:revogado:" + SID)).isTrue();
    assertThat(redisTemplate.hasKey("iam:revogado-usuario:" + USUARIO)).isTrue();
    assertThat(
            jdbc.sql("SELECT count(*) FROM registro_auditoria WHERE tipo = 'REVOGACAO'")
                .query(Long.class)
                .single())
        .isEqualTo(1L);

    // 6) Logout: apaga a sessão, encerra no Keycloak e o cookie deixa de valer
    redisTemplate.delete("iam:revogado:" + SID);
    String l2 = mvc.perform(get("/auth/login")).andReturn().getResponse().getHeader("Location");
    String d1 =
        cookie(
            mvc.perform(
                    get("/auth/callback")
                        .param("code", "xyz")
                        .param("state", l2.replaceAll(".*[?&]state=([^&]+).*", "$1")))
                .andReturn());
    mvc.perform(
            post("/auth/logout")
                .header("X-Requested-With", "pulsepass")
                .cookie(new Cookie("PP_SESSAO", d1)))
        .andExpect(status().isNoContent());
    refresh(d1).andExpect(status().isUnauthorized());
    assertThat(redisTemplate.hasKey("iam:revogado:" + SID)).isTrue();
    keycloak.verify(
        postRequestedFor(urlEqualTo("/realms/pulsepass/protocol/openid-connect/logout")));

    // Auditoria registrou login, refresh e logout
    List<String> tipos =
        jdbc.sql("SELECT DISTINCT tipo FROM registro_auditoria").query(String.class).list();
    assertThat(tipos).contains("LOGIN", "REFRESH", "LOGOUT", "REVOGACAO");
  }

  @Test
  void solicitacaoAprovacaoComPapelNoKeycloakEOutbox() throws Exception {
    UUID cliente = UUID.randomUUID();
    UUID admin = UUID.randomUUID();
    mvc.perform(
            post("/organizadores/solicitacoes")
                .with(usuario(cliente, "CLIENTE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"razaoSocial\":\"Eventos Sul\",\"documento\":\"11.222.333/0001-81\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.estado").value("SOLICITADO"));
    mvc.perform(
            post("/organizadores/solicitacoes")
                .with(usuario(cliente, "CLIENTE"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"razaoSocial\":\"Eventos Sul\",\"documento\":\"123\"}"))
        .andExpect(status().is4xxClientError());

    // Cliente não acessa a área de admin
    mvc.perform(get("/admin/organizadores").with(usuario(cliente, "CLIENTE")))
        .andExpect(status().isForbidden());

    mvc.perform(
            patch("/admin/organizadores/" + cliente)
                .with(usuario(admin, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decisao\":\"RECUSAR\"}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.codigo").value("MOTIVO_OBRIGATORIO"));
    mvc.perform(
            patch("/admin/organizadores/" + cliente)
                .with(usuario(admin, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decisao\":\"APROVAR\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.estado").value("APROVADO"));
    mvc.perform(
            patch("/admin/organizadores/" + cliente)
                .with(usuario(admin, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decisao\":\"APROVAR\"}"))
        .andExpect(status().isConflict());

    keycloak.verify(
        postRequestedFor(
                urlPathEqualTo("/admin/realms/pulsepass/users/" + cliente + "/role-mappings/realm"))
            .withRequestBody(containing("organizador")));
    await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(
            () ->
                assertThat(
                        jdbc.sql(
                                "SELECT count(*) FROM outbox WHERE tipo = 'OrganizadorAprovado' AND chave = ? "
                                    + "AND publicado_em IS NOT NULL")
                            .param(cliente.toString())
                            .query(Long.class)
                            .single())
                    .isEqualTo(1L));

    mvc.perform(
            get("/admin/auditoria")
                .param("usuarioId", cliente.toString())
                .with(usuario(admin, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].tipo").value("APROVACAO"));

    // I11: auditoria append-only no próprio banco
    assertThatThrownBy(() -> jdbc.sql("UPDATE registro_auditoria SET tipo = 'X'").update())
        .hasMessageContaining("append-only");
    assertThatThrownBy(() -> jdbc.sql("DELETE FROM registro_auditoria").update())
        .hasMessageContaining("append-only");
  }

  private org.springframework.test.web.servlet.ResultActions refresh(String c) throws Exception {
    return mvc.perform(
        post("/auth/refresh")
            .header("X-Requested-With", "pulsepass")
            .cookie(new Cookie("PP_SESSAO", c)));
  }

  private void envelhecerUso(String id) throws Exception {
    String chaveUso = "iam:sessao-usada:" + id;
    Map<?, ?> v = mapper.readValue(redisTemplate.opsForValue().get(chaveUso), Map.class);
    redisTemplate
        .opsForValue()
        .set(
            chaveUso,
            mapper.writeValueAsString(
                Map.of(
                    "familia",
                    v.get("familia"),
                    "usuarioId",
                    v.get("usuarioId"),
                    "quando",
                    Instant.now().minusSeconds(60).toString())));
  }

  private static String cookie(MvcResult r) {
    String h = r.getResponse().getHeader("Set-Cookie");
    assertThat(h).isNotNull();
    return h.substring("PP_SESSAO=".length(), h.indexOf(';'));
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor usuario(
      UUID id, String papel) {
    return jwt()
        .jwt(
            j ->
                j.subject(id.toString())
                    .claim("name", "Teste " + papel)
                    .claim("email", papel.toLowerCase() + "@pulsepass.local"))
        .authorities(new SimpleGrantedAuthority("ROLE_" + papel));
  }
}
