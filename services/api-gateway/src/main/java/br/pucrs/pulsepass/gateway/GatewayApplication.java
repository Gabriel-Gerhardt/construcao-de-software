package br.pucrs.pulsepass.gateway;

import br.pucrs.pulsepass.gateway.domain.PoliticaBorda;
import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;

/**
 * API Gateway (Spring Cloud Gateway): única porta de entrada da API. Valida o JWT, recusa tokens
 * revogados (consulta ao Redis do IAM), limita a taxa por usuário/IP e roteia para os serviços. Os
 * serviços revalidam o JWT e o papel (defesa em profundidade, RNF18).
 */
@SpringBootApplication
@EnableWebFluxSecurity
public class GatewayApplication {

  public static void main(String[] args) {
    SpringApplication.run(GatewayApplication.class, args);
  }

  @Bean
  SecurityWebFilterChain seguranca(ServerHttpSecurity http, ReactiveJwtDecoder decoder) {
    return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
        .authorizeExchange(
            a ->
                a.pathMatchers(
                        "/auth/**",
                        "/ws/**",
                        "/actuator/health/**",
                        "/actuator/info",
                        "/actuator/prometheus")
                    .permitAll()
                    .pathMatchers(HttpMethod.GET, "/api/eventos", "/api/eventos/**")
                    .permitAll()
                    .pathMatchers(HttpMethod.POST, "/api/telemetria/eventos")
                    .permitAll()
                    .pathMatchers("/api/**")
                    .authenticated()
                    .anyExchange()
                    .denyAll())
        .oauth2ResourceServer(
            o ->
                o.jwt(
                    j ->
                        j.jwtDecoder(decoder)
                            .jwtAuthenticationConverter(
                                new ReactiveJwtAuthenticationConverterAdapter(papeis()))))
        .build();
  }

  @Bean
  ReactiveJwtDecoder jwtDecoder(
      @Value("${pulsepass.security.jwk-set-uri}") String jwks,
      @Value("${pulsepass.security.issuer:}") String issuer) {
    NimbusReactiveJwtDecoder d = NimbusReactiveJwtDecoder.withJwkSetUri(jwks).build();
    d.setJwtValidator(
        issuer.isBlank()
            ? JwtValidators.createDefault()
            : new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer)));
    return d;
  }

  private static Converter<Jwt, AbstractAuthenticationToken> papeis() {
    return jwt -> {
      Object ra = jwt.getClaims().get("realm_access");
      List<GrantedAuthority> auth = new java.util.ArrayList<>();
      if (ra instanceof Map<?, ?> m && m.get("roles") instanceof Collection<?> roles) {
        roles.forEach(
            r ->
                auth.add(
                    new SimpleGrantedAuthority(
                        "ROLE_" + String.valueOf(r).toUpperCase(java.util.Locale.ROOT))));
      }
      return new JwtAuthenticationToken(jwt, auth, jwt.getSubject());
    };
  }

  /** Chave do limite de pedidos: separada da geral para não dividir o mesmo balde no Redis. */
  @Bean
  KeyResolver chavePedidos(KeyResolver chaveUsuarioOuIp) {
    return exchange -> chaveUsuarioOuIp.resolve(exchange).map(k -> "pedidos:" + k);
  }

  /** Chave do RequestRateLimiter: {@code sub} do token ou IP. */
  @Bean
  @org.springframework.context.annotation.Primary
  KeyResolver chaveUsuarioOuIp() {
    return exchange ->
        exchange
            .getPrincipal()
            .map(p -> Optional.ofNullable(p.getName()))
            .defaultIfEmpty(Optional.empty())
            .map(
                sub ->
                    PoliticaBorda.chaveLimite(
                        sub.orElse(null),
                        exchange.getRequest().getHeaders().getFirst("X-Forwarded-For"),
                        Optional.ofNullable(exchange.getRequest().getRemoteAddress())
                            .map(InetSocketAddress::getHostString)
                            .orElse(null)));
  }
}
