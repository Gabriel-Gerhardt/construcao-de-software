package br.pucrs.pulsepass.payment.adapters;

import br.pucrs.pulsepass.payment.domain.Gateway;
import br.pucrs.pulsepass.payment.domain.Gateway.Autorizacao;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** API do simulador. Exige a chave de API em {@code X-Api-Key} (variável de ambiente). */
@RestController
public class GatewayController {

  /** Corpo da autorização. */
  public record PedidoAutorizacao(long valorCentavos, String cartaoFinal) {}

  private final Gateway gateway;
  private final String apiKey;

  public GatewayController(Gateway gateway, @Value("${simulador.api-key}") String apiKey) {
    this.gateway = gateway;
    this.apiKey = apiKey;
  }

  @PostMapping("/autorizacoes")
  ResponseEntity<Autorizacao> autorizar(
      @RequestHeader("X-Api-Key") String chave,
      @RequestHeader("Idempotency-Key") UUID pagamentoId,
      @RequestBody PedidoAutorizacao corpo)
      throws InterruptedException {
    verificar(chave);
    return ResponseEntity.ok(
        gateway.autorizar(pagamentoId, corpo.valorCentavos(), corpo.cartaoFinal()));
  }

  @PostMapping("/autorizacoes/{id}/captura")
  ResponseEntity<Autorizacao> capturar(
      @RequestHeader("X-Api-Key") String chave, @PathVariable UUID id)
      throws InterruptedException {
    verificar(chave);
    return ResponseEntity.ok(gateway.capturar(id));
  }

  @PostMapping("/autorizacoes/{id}/cancelamento")
  ResponseEntity<Autorizacao> cancelar(
      @RequestHeader("X-Api-Key") String chave, @PathVariable UUID id)
      throws InterruptedException {
    verificar(chave);
    return ResponseEntity.ok(gateway.cancelar(id));
  }

  @GetMapping("/autorizacoes/{id}")
  ResponseEntity<Autorizacao> consultar(
      @RequestHeader("X-Api-Key") String chave, @PathVariable UUID id)
      throws InterruptedException {
    verificar(chave);
    Autorizacao a = gateway.consultar(id);
    return a == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(a);
  }

  /** Altera o modo global (NORMAL, RECUSAR_TUDO, INDISPONIVEL, LENTO) para demonstrações. */
  @PutMapping("/modo")
  Map<String, String> modo(@RequestHeader("X-Api-Key") String chave,
      @RequestBody Map<String, String> corpo) {
    if (!apiKey.equals(chave)) {
      throw new SecurityException("chave inválida");
    }
    gateway.alterarModo(Gateway.Modo.valueOf(corpo.get("modo")));
    return Map.of("modo", gateway.modo().name());
  }

  private void verificar(String chave) throws InterruptedException {
    if (!apiKey.equals(chave)) {
      throw new SecurityException("chave inválida");
    }
    switch (gateway.modo()) {
      case INDISPONIVEL -> throw new IndisponivelException();
      case LENTO -> Thread.sleep(3000);
      default -> {
        // segue normalmente
      }
    }
  }

  @ExceptionHandler(SecurityException.class)
  ResponseEntity<Map<String, String>> naoAutorizado(SecurityException e) {
    return ResponseEntity.status(401).body(Map.of("erro", e.getMessage()));
  }

  @ExceptionHandler(IndisponivelException.class)
  ResponseEntity<Map<String, String>> indisponivel() {
    return ResponseEntity.status(503).body(Map.of("erro", "gateway indisponível"));
  }

  @ExceptionHandler(IllegalStateException.class)
  ResponseEntity<Map<String, String>> estado(IllegalStateException e) {
    return ResponseEntity.status(409).body(Map.of("erro", e.getMessage()));
  }

  /** Indisponibilidade simulada. */
  static class IndisponivelException extends RuntimeException {}

  /** Registro do domínio como bean. */
  @Configuration(proxyBeanMethods = false)
  static class Config {
    @Bean
    Gateway gateway() {
      return new Gateway();
    }
  }
}
