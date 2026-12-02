package br.pucrs.pulsepass.commons.security;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Instant;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Obtém e reutiliza tokens de <i>client credentials</i> do Keycloak para chamadas serviço a serviço
 * (documento 1, seção 1.3.2). O token é renovado 30 s antes de expirar.
 */
public class ClientCredentialsTokenProvider {

  private final RestClient http;
  private final String tokenUri;
  private final String clientId;
  private final String clientSecret;
  private final Clock clock;
  private volatile String token;
  private volatile Instant expiraEm = Instant.EPOCH;

  public ClientCredentialsTokenProvider(
      RestClient.Builder builder,
      String tokenUri,
      String clientId,
      String clientSecret,
      Clock clock) {
    this.http = builder.build();
    this.tokenUri = tokenUri;
    this.clientId = clientId;
    this.clientSecret = clientSecret;
    this.clock = clock;
  }

  public synchronized String token() {
    Instant agora = Instant.now(clock);
    if (token != null && agora.isBefore(expiraEm.minusSeconds(30))) {
      return token;
    }
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "client_credentials");
    form.add("client_id", clientId);
    form.add("client_secret", clientSecret);
    JsonNode resp =
        http.post()
            .uri(tokenUri)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body(form)
            .retrieve()
            .body(JsonNode.class);
    if (resp == null || !resp.hasNonNull("access_token")) {
      throw new IllegalStateException("Keycloak não devolveu access_token para " + clientId);
    }
    token = resp.get("access_token").asText();
    expiraEm = agora.plusSeconds(resp.path("expires_in").asLong(60));
    return token;
  }
}
