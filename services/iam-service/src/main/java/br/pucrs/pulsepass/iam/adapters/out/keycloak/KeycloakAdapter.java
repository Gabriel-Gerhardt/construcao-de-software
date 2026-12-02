package br.pucrs.pulsepass.iam.adapters.out.keycloak;

import br.pucrs.pulsepass.commons.security.ClientCredentialsTokenProvider;
import br.pucrs.pulsepass.iam.application.port.Portas.Identidade;
import br.pucrs.pulsepass.iam.application.port.Portas.LeitorToken;
import br.pucrs.pulsepass.iam.application.port.Portas.ProvedorIdentidade;
import br.pucrs.pulsepass.iam.application.port.Portas.TokenRecusadoException;
import br.pucrs.pulsepass.iam.application.port.Portas.Tokens;
import br.pucrs.pulsepass.iam.application.port.Portas.UsuarioResumo;
import br.pucrs.pulsepass.iam.domain.Papel;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Keycloak via OIDC (Authorization Code + PKCE, refresh, logout) e Admin REST API (papéis). A URL
 * pública é a que o navegador vê; a interna é a da rede Docker.
 */
@Component
public class KeycloakAdapter implements ProvedorIdentidade, LeitorToken {

  private final RestClient http;
  private final ClientCredentialsTokenProvider contaServico;
  private final JwtDecoder decoder;
  private final String urlPublica;
  private final String urlInterna;
  private final String realm;
  private final String clientId;
  private final String clientSecret;
  private final String callback;

  public KeycloakAdapter(
      RestClient.Builder builder,
      ClientCredentialsTokenProvider contaServico,
      JwtDecoder decoder,
      @Value("${pulsepass.keycloak.url-publica}") String urlPublica,
      @Value("${pulsepass.keycloak.url-interna}") String urlInterna,
      @Value("${pulsepass.keycloak.realm:pulsepass}") String realm,
      @Value("${pulsepass.keycloak.client-id}") String clientId,
      @Value("${pulsepass.keycloak.client-secret}") String clientSecret,
      @Value("${pulsepass.iam.callback-url}") String callback) {
    SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
    f.setConnectTimeout(2000);
    f.setReadTimeout(5000);
    this.http = builder.requestFactory(f).build();
    this.contaServico = contaServico;
    this.decoder = decoder;
    this.urlPublica = urlPublica;
    this.urlInterna = urlInterna;
    this.realm = realm;
    this.clientId = clientId;
    this.clientSecret = clientSecret;
    this.callback = callback;
  }

  @Override
  public String urlAutorizacao(String state, String desafioPkce) {
    return urlPublica
        + "/realms/"
        + realm
        + "/protocol/openid-connect/auth"
        + "?response_type=code&scope=openid%20profile%20email"
        + "&client_id="
        + enc(clientId)
        + "&redirect_uri="
        + enc(callback)
        + "&state="
        + enc(state)
        + "&code_challenge="
        + enc(desafioPkce)
        + "&code_challenge_method=S256";
  }

  @Override
  public Tokens trocarCodigo(String codigo, String verificador) {
    MultiValueMap<String, String> f = form("authorization_code");
    f.add("code", codigo);
    f.add("redirect_uri", callback);
    f.add("code_verifier", verificador);
    return token(f);
  }

  @Override
  public Tokens renovar(String refreshToken) {
    MultiValueMap<String, String> f = form("refresh_token");
    f.add("refresh_token", refreshToken);
    return token(f);
  }

  @Override
  public void encerrar(String refreshToken) {
    MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
    f.add("client_id", clientId);
    f.add("client_secret", clientSecret);
    f.add("refresh_token", refreshToken);
    http.post()
        .uri(oidc("logout"))
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .body(f)
        .retrieve()
        .toBodilessEntity();
  }

  @Override
  public void encerrarTodas(UUID usuarioId) {
    http.post()
        .uri(admin("/users/" + usuarioId + "/logout"))
        .header("Authorization", "Bearer " + contaServico.token())
        .retrieve()
        .toBodilessEntity();
  }

  @Override
  public Set<Papel> papeis(UUID usuarioId) {
    JsonNode lista =
        http.get()
            .uri(admin("/users/" + usuarioId + "/role-mappings/realm"))
            .header("Authorization", "Bearer " + contaServico.token())
            .retrieve()
            .body(JsonNode.class);
    Set<Papel> r = EnumSet.noneOf(Papel.class);
    if (lista != null) {
      lista.forEach(n -> Papel.deKeycloak(n.path("name").asText()).ifPresent(r::add));
    }
    return r;
  }

  @Override
  public void conceder(UUID usuarioId, Papel papel) {
    http.post()
        .uri(admin("/users/" + usuarioId + "/role-mappings/realm"))
        .header("Authorization", "Bearer " + contaServico.token())
        .contentType(MediaType.APPLICATION_JSON)
        .body(List.of(papel(papel)))
        .retrieve()
        .toBodilessEntity();
  }

  @Override
  public void remover(UUID usuarioId, Papel papel) {
    http.method(org.springframework.http.HttpMethod.DELETE)
        .uri(admin("/users/" + usuarioId + "/role-mappings/realm"))
        .header("Authorization", "Bearer " + contaServico.token())
        .contentType(MediaType.APPLICATION_JSON)
        .body(List.of(papel(papel)))
        .retrieve()
        .toBodilessEntity();
  }

  @Override
  public List<UsuarioResumo> comPapel(Papel papel) {
    JsonNode lista =
        http.get()
            .uri(admin("/roles/" + papel.nomeKeycloak() + "/users?max=500"))
            .header("Authorization", "Bearer " + contaServico.token())
            .retrieve()
            .body(JsonNode.class);
    List<UsuarioResumo> r = new ArrayList<>();
    if (lista != null) {
      for (JsonNode u : lista) {
        String nome = (u.path("firstName").asText("") + " " + u.path("lastName").asText("")).trim();
        r.add(
            new UsuarioResumo(
                UUID.fromString(u.get("id").asText()),
                nome.isEmpty() ? u.path("username").asText() : nome,
                u.path("email").asText(null),
                EnumSet.of(papel)));
      }
    }
    return r;
  }

  /** Valida assinatura, emissor e validade do access token e extrai a identidade. */
  @Override
  public Identidade ler(String accessToken) {
    Jwt jwt = decoder.decode(accessToken);
    Set<Papel> papeis = EnumSet.noneOf(Papel.class);
    Object ra = jwt.getClaims().get("realm_access");
    if (ra instanceof Map<?, ?> m && m.get("roles") instanceof Collection<?> roles) {
      roles.forEach(x -> Papel.deKeycloak(String.valueOf(x)).ifPresent(papeis::add));
    }
    String nome = jwt.getClaimAsString("name");
    if (nome == null || nome.isBlank()) {
      nome = jwt.getClaimAsString("preferred_username");
    }
    return new Identidade(
        UUID.fromString(jwt.getSubject()),
        nome,
        jwt.getClaimAsString("email"),
        jwt.getClaimAsString("sid"),
        papeis);
  }

  private Map<String, Object> papel(Papel p) {
    JsonNode rep =
        http.get()
            .uri(admin("/roles/" + p.nomeKeycloak()))
            .header("Authorization", "Bearer " + contaServico.token())
            .retrieve()
            .body(JsonNode.class);
    if (rep == null || !rep.hasNonNull("id")) {
      throw new IllegalStateException("Papel inexistente no Keycloak: " + p.nomeKeycloak());
    }
    return Map.of("id", rep.get("id").asText(), "name", rep.get("name").asText());
  }

  private Tokens token(MultiValueMap<String, String> f) {
    try {
      JsonNode r =
          http.post()
              .uri(oidc("token"))
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .body(f)
              .retrieve()
              .body(JsonNode.class);
      if (r == null || !r.hasNonNull("access_token")) {
        throw new TokenRecusadoException("Resposta sem access_token");
      }
      return new Tokens(
          r.get("access_token").asText(),
          r.path("expires_in").asLong(300),
          r.path("refresh_token").asText(null));
    } catch (HttpClientErrorException e) {
      // 400 invalid_grant: código usado, refresh revogado/expirado ou sessão encerrada
      throw new TokenRecusadoException("Keycloak recusou: " + e.getStatusCode());
    }
  }

  private MultiValueMap<String, String> form(String grant) {
    MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
    f.add("grant_type", grant);
    f.add("client_id", clientId);
    f.add("client_secret", clientSecret);
    return f;
  }

  private String oidc(String fim) {
    return urlInterna + "/realms/" + realm + "/protocol/openid-connect/" + fim;
  }

  private String admin(String caminho) {
    return urlInterna + "/admin/realms/" + realm + caminho;
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }
}
