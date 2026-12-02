package br.pucrs.pulsepass.checkout.adapters.out.http;

import br.pucrs.pulsepass.checkout.application.port.Portas.Inventario;
import br.pucrs.pulsepass.commons.security.ClientCredentialsTokenProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Cliente interno do Inventário ({@code /internal/reservas}), autenticado com token de client
 * credentials do Keycloak. Todas as operações são idempotentes do lado do Inventário (por {@code
 * pedidoId}), por isso podem ser repetidas com segurança.
 */
@Component
public class InventarioHttpClient implements Inventario {

  private final RestClient http;
  private final ClientCredentialsTokenProvider tokens;
  private final ObjectMapper mapper;
  private final CircuitBreaker cb;
  private final Retry retry;

  public InventarioHttpClient(
      RestClient.Builder builder,
      @Value("${pulsepass.inventario.url}") String url,
      ClientCredentialsTokenProvider tokens,
      ObjectMapper mapper,
      CircuitBreakerRegistry cbs,
      RetryRegistry retries) {
    this.http =
        builder
            .clone()
            .baseUrl(url)
            .requestFactory(Resiliencia.fabricaComTimeout(1000, 2000))
            .build();
    this.tokens = tokens;
    this.mapper = mapper;
    this.cb = cbs.circuitBreaker("inventario");
    this.retry = retries.retry("inventario");
  }

  @Override
  public Reserva reservar(UUID pedidoId, UUID compradorId, UUID eventoId, List<UUID> assentos) {
    JsonNode r =
        Resiliencia.executar(
            cb,
            retry,
            mapper,
            () ->
                http.post()
                    .uri("/internal/reservas")
                    .headers(h -> h.setBearerAuth(tokens.token()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(
                        Map.of(
                            "pedidoId",
                            pedidoId,
                            "compradorId",
                            compradorId,
                            "eventoId",
                            eventoId,
                            "assentos",
                            assentos))
                    .retrieve()
                    .body(JsonNode.class));
    List<ItemReservado> itens = new ArrayList<>();
    for (JsonNode i : r.path("itens")) {
      itens.add(
          new ItemReservado(
              UUID.fromString(i.get("assentoId").asText()),
              UUID.fromString(i.get("loteId").asText()),
              i.get("precoCentavos").asLong(),
              i.get("descricao").asText()));
    }
    return new Reserva(
        UUID.fromString(r.get("id").asText()), Instant.parse(r.get("expiraEm").asText()), itens);
  }

  @Override
  public void confirmar(UUID reservaId, UUID pedidoId) {
    Resiliencia.executar(
        cb,
        retry,
        mapper,
        () ->
            http.post()
                .uri("/internal/reservas/{id}/confirmacao", reservaId)
                .headers(h -> h.setBearerAuth(tokens.token()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("pedidoId", pedidoId))
                .retrieve()
                .toBodilessEntity());
  }

  @Override
  public void liberar(UUID reservaId, UUID pedidoId, String motivo) {
    Resiliencia.executar(
        cb,
        retry,
        mapper,
        () ->
            http.post()
                .uri("/internal/reservas/{id}/liberacao", reservaId)
                .headers(h -> h.setBearerAuth(tokens.token()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("pedidoId", pedidoId, "motivo", motivo))
                .retrieve()
                .toBodilessEntity());
  }
}
