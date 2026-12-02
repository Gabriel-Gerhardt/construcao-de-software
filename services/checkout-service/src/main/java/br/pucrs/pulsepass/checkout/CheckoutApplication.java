package br.pucrs.pulsepass.checkout;

import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.commons.kafka.KafkaErrorHandlingConfig;
import br.pucrs.pulsepass.commons.outbox.OutboxConfig;
import br.pucrs.pulsepass.commons.security.ClientCredentialsTokenProvider;
import br.pucrs.pulsepass.commons.security.SegurancaPadrao;
import br.pucrs.pulsepass.commons.web.ApiExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.client.RestClient;

/** Checkout Service: pedido, FSM, Idempotency-Key, pagamento e Outbox (módulo 3). */
@SpringBootApplication
@Import({
  OutboxConfig.class,
  KafkaErrorHandlingConfig.class,
  SegurancaPadrao.class,
  ApiExceptionHandler.class
})
public class CheckoutApplication {

  public static void main(String[] args) {
    SpringApplication.run(CheckoutApplication.class, args);
  }

  @Bean
  SecurityFilterChain seguranca(HttpSecurity http, JwtDecoder decoder) throws Exception {
    return SegurancaPadrao.cadeia(http, decoder);
  }

  @Bean
  EnvelopeParser envelopeParser(ObjectMapper mapper) {
    return new EnvelopeParser(mapper);
  }

  @Bean
  ClientCredentialsTokenProvider tokenProvider(
      RestClient.Builder builder,
      @Value("${pulsepass.service-account.token-uri}") String tokenUri,
      @Value("${pulsepass.service-account.client-id}") String clientId,
      @Value("${pulsepass.service-account.client-secret}") String secret,
      Clock clock) {
    return new ClientCredentialsTokenProvider(builder, tokenUri, clientId, secret, clock);
  }
}
