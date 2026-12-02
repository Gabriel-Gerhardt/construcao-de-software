package br.pucrs.pulsepass.checkout.adapters.out.http;

import br.pucrs.pulsepass.checkout.application.port.Portas.GatewayPagamento;
import br.pucrs.pulsepass.checkout.application.port.Portas.RecusaNegocioException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Cliente do simulador de gateway financeiro. A {@code Idempotency-Key} enviada é o {@code
 * pagamentoId}: repetições não geram nova cobrança (ADR-003). Timeout de 2 s (US24).
 */
@Component
public class GatewayPagamentoHttpClient implements GatewayPagamento {

  private final RestClient http;
  private final ObjectMapper mapper;
  private final CircuitBreaker cb;
  private final Retry retry;

  public GatewayPagamentoHttpClient(
      RestClient.Builder builder,
      @Value("${pulsepass.gateway.url}") String url,
      @Value("${pulsepass.gateway.api-key}") String apiKey,
      ObjectMapper mapper,
      CircuitBreakerRegistry cbs,
      RetryRegistry retries) {
    this.http =
        builder
            .clone()
            .baseUrl(url)
            .defaultHeader("X-Api-Key", apiKey)
            .requestFactory(Resiliencia.fabricaComTimeout(1000, 2000))
            .build();
    this.mapper = mapper;
    this.cb = cbs.circuitBreaker("gateway-pagamento");
    this.retry = retries.retry("gateway-pagamento");
  }

  @Override
  public Resposta autorizar(UUID pagamentoId, long valorCentavos, String cartaoFinal) {
    return resposta(
        Resiliencia.executar(
            cb,
            retry,
            mapper,
            () ->
                http.post()
                    .uri("/autorizacoes")
                    .header("Idempotency-Key", pagamentoId.toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("valorCentavos", valorCentavos, "cartaoFinal", cartaoFinal))
                    .retrieve()
                    .body(JsonNode.class)));
  }

  @Override
  public Resposta capturar(UUID pagamentoId) {
    return resposta(
        Resiliencia.executar(
            cb,
            retry,
            mapper,
            () ->
                http.post()
                    .uri("/autorizacoes/{id}/captura", pagamentoId)
                    .retrieve()
                    .body(JsonNode.class)));
  }

  @Override
  public Resposta cancelar(UUID pagamentoId) {
    return resposta(
        Resiliencia.executar(
            cb,
            retry,
            mapper,
            () ->
                http.post()
                    .uri("/autorizacoes/{id}/cancelamento", pagamentoId)
                    .retrieve()
                    .body(JsonNode.class)));
  }

  @Override
  public Resposta consultar(UUID pagamentoId) {
    try {
      return resposta(
          Resiliencia.executar(
              cb,
              retry,
              mapper,
              () ->
                  http.get()
                      .uri("/autorizacoes/{id}", pagamentoId)
                      .retrieve()
                      .body(JsonNode.class)));
    } catch (RecusaNegocioException e) {
      if (e.status() == 404) {
        return new Resposta(Resultado.DESCONHECIDO, null);
      }
      throw e;
    }
  }

  private static Resposta resposta(JsonNode n) {
    String estado = n == null ? "" : n.path("estado").asText();
    Resultado r =
        switch (estado) {
          case "AUTORIZADO" -> Resultado.AUTORIZADO;
          case "RECUSADO" -> Resultado.RECUSADO;
          case "CAPTURADO" -> Resultado.CAPTURADO;
          case "CANCELADO" -> Resultado.CANCELADO;
          default -> Resultado.DESCONHECIDO;
        };
    return new Resposta(r, n == null ? null : n.path("referencia").asText(null));
  }
}
