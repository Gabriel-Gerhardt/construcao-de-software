package br.pucrs.pulsepass.telemetry;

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

/** Telemetry Service: navegação, agregados e painéis (módulo 5). */
@SpringBootApplication
@Import({
  OutboxConfig.class,
  KafkaErrorHandlingConfig.class,
  SegurancaPadrao.class,
  ApiExceptionHandler.class
})
public class TelemetryApplication {

  public static void main(String[] args) {
    SpringApplication.run(TelemetryApplication.class, args);
  }

  @Bean
  SecurityFilterChain seguranca(HttpSecurity http, JwtDecoder decoder) throws Exception {
    return SegurancaPadrao.cadeia(http, decoder, "POST /telemetria/eventos");
  }

  @Bean
  EnvelopeParser envelopeParser(ObjectMapper mapper) {
    return new EnvelopeParser(mapper);
  }
}
