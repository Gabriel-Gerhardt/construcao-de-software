package br.pucrs.pulsepass.commons.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Configuração padrão de <i>resource server</i> para os serviços Spring MVC (RNF18, RNF20). Cada
 * serviço revalida a assinatura, a expiração e o emissor do JWT, e verifica papéis com
 * {@code @PreAuthorize}.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
public class SegurancaPadrao {

  @Bean
  JwtDecoder jwtDecoder(
      @Value("${pulsepass.security.jwk-set-uri}") String jwkSetUri,
      @Value("${pulsepass.security.issuer:}") String issuer) {
    return KeycloakJwtSupport.decoder(jwkSetUri, issuer);
  }

  /**
   * Monta a cadeia de filtros.
   *
   * @param publicos rotas públicas no formato {@code "GET /eventos/**"} ou {@code "/auth/**"}
   */
  public static SecurityFilterChain cadeia(
      HttpSecurity http, JwtDecoder decoder, String... publicos) throws Exception {
    http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            a -> {
              a.requestMatchers(
                      "/actuator/health/**",
                      "/actuator/info",
                      "/actuator/prometheus",
                      "/v3/api-docs/**",
                      "/swagger-ui/**",
                      "/swagger-ui.html",
                      "/error")
                  .permitAll();
              for (String p : publicos) {
                String[] partes = p.trim().split("\\s+");
                if (partes.length == 2) {
                  a.requestMatchers(HttpMethod.valueOf(partes[0]), partes[1]).permitAll();
                } else {
                  a.requestMatchers(partes[0]).permitAll();
                }
              }
              a.anyRequest().authenticated();
            })
        .oauth2ResourceServer(
            o ->
                o.jwt(
                    j ->
                        j.decoder(decoder)
                            .jwtAuthenticationConverter(KeycloakJwtSupport.conversor())));
    return http.build();
  }
}
