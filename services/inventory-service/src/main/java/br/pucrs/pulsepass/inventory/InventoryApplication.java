package br.pucrs.pulsepass.inventory;

import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.commons.kafka.KafkaErrorHandlingConfig;
import br.pucrs.pulsepass.commons.outbox.OutboxConfig;
import br.pucrs.pulsepass.commons.security.SegurancaPadrao;
import br.pucrs.pulsepass.commons.web.ApiExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/** Inventory Service: catálogo, mapa, lotes, reserva atômica e expiração (módulo 2). */
@SpringBootApplication
@Import({
  OutboxConfig.class,
  KafkaErrorHandlingConfig.class,
  SegurancaPadrao.class,
  ApiExceptionHandler.class
})
public class InventoryApplication {

  public static void main(String[] args) {
    SpringApplication.run(InventoryApplication.class, args);
  }

  @Bean
  SecurityFilterChain seguranca(HttpSecurity http, JwtDecoder decoder) throws Exception {
    return SegurancaPadrao.cadeia(http, decoder, "GET /eventos", "GET /eventos/**");
  }

  @Bean
  EnvelopeParser envelopeParser(ObjectMapper mapper) {
    return new EnvelopeParser(mapper);
  }
}
