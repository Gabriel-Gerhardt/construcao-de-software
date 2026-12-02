package br.pucrs.pulsepass.realtime;

import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.commons.security.KeycloakJwtSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/** Realtime Service: avisos de assentos e pedidos via WebSocket/STOMP (US20, US28). */
@SpringBootApplication
public class RealtimeApplication {

  public static void main(String[] args) {
    SpringApplication.run(RealtimeApplication.class, args);
  }

  /** O handshake é aberto; a autenticação acontece no frame STOMP CONNECT. */
  @Bean
  SecurityFilterChain seguranca(HttpSecurity http) throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .authorizeHttpRequests(
            a ->
                a.requestMatchers(
                        "/ws/**", "/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                    .permitAll()
                    .anyRequest()
                    .denyAll())
        .build();
  }

  @Bean
  JwtDecoder jwtDecoder(
      @Value("${pulsepass.security.jwk-set-uri}") String jwkSetUri,
      @Value("${pulsepass.security.issuer:}") String issuer) {
    return KeycloakJwtSupport.decoder(jwkSetUri, issuer);
  }

  @Bean
  EnvelopeParser envelopeParser(ObjectMapper mapper) {
    return new EnvelopeParser(mapper);
  }
}
