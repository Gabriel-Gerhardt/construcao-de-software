package br.pucrs.pulsepass.checkout.adapters.out.http;

import br.pucrs.pulsepass.checkout.application.port.Portas.IndisponivelException;
import br.pucrs.pulsepass.checkout.application.port.Portas.RecusaNegocioException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import java.util.function.Supplier;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/**
 * Timeout, retry com backoff e circuit breaker nas chamadas síncronas (RNF15, US24). Erros 4xx são
 * respostas de negócio (não contam como falha e não são repetidos); timeouts, 5xx e circuito aberto
 * viram {@link IndisponivelException}.
 */
final class Resiliencia {

  private Resiliencia() {}

  static SimpleClientHttpRequestFactory fabricaComTimeout(int connectMs, int readMs) {
    SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
    f.setConnectTimeout(connectMs);
    f.setReadTimeout(readMs);
    return f;
  }

  static <T> T executar(CircuitBreaker cb, Retry retry, ObjectMapper mapper, Supplier<T> chamada) {
    Supplier<T> decorada =
        CircuitBreaker.decorateSupplier(cb, Retry.decorateSupplier(retry, chamada));
    try {
      return decorada.get();
    } catch (HttpClientErrorException e) {
      throw new RecusaNegocioException(
          e.getStatusCode().value(), codigo(mapper, e), e.getStatusText());
    } catch (CallNotPermittedException e) {
      throw new IndisponivelException("Circuito aberto: " + cb.getName(), e);
    } catch (RestClientException e) {
      throw new IndisponivelException(cb.getName() + " indisponível: " + e.getMessage(), e);
    }
  }

  private static String codigo(ObjectMapper mapper, HttpClientErrorException e) {
    try {
      JsonNode n = mapper.readTree(e.getResponseBodyAsString());
      if (n != null && n.hasNonNull("codigo")) {
        return n.get("codigo").asText();
      }
    } catch (Exception ignorado) {
      // corpo sem JSON: usa o status
    }
    return "HTTP_" + e.getStatusCode().value();
  }
}
