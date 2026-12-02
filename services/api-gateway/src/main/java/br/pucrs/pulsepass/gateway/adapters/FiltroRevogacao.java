package br.pucrs.pulsepass.gateway.adapters;

import br.pucrs.pulsepass.gateway.domain.PoliticaBorda;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Recusa (401) tokens de sessões revogadas pelo IAM: logout, reuso de refresh, bloqueio ou perda de
 * papel. Como a consulta é feita a cada requisição, a revogação vale em ≤ 5 s (RNF19). Se o Redis
 * cair, a requisição segue (falha aberta) e o token expira em até 5 min. [Decisão do grupo]
 */
@Component
public class FiltroRevogacao implements GlobalFilter, Ordered {

  private final ReactiveStringRedisTemplate redis;
  private final MeterRegistry metricas;

  public FiltroRevogacao(ReactiveStringRedisTemplate redis, MeterRegistry metricas) {
    this.redis = redis;
    this.metricas = metricas;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    return exchange
        .getPrincipal()
        .filter(JwtAuthenticationToken.class::isInstance)
        .cast(JwtAuthenticationToken.class)
        .flatMap(
            auth -> {
              String sid = auth.getToken().getClaimAsString("sid");
              Mono<Boolean> sidRevogado =
                  sid == null ? Mono.just(false) : redis.hasKey("iam:revogado:" + sid);
              Mono<Long> desde =
                  redis
                      .opsForValue()
                      .get("iam:revogado-usuario:" + auth.getName())
                      .map(Long::parseLong)
                      .defaultIfEmpty(-1L);
              return Mono.zip(sidRevogado, desde)
                  .map(
                      t ->
                          PoliticaBorda.revogado(
                              t.getT1(),
                              auth.getToken().getIssuedAt(),
                              t.getT2() < 0 ? null : t.getT2()));
            })
        .onErrorReturn(false)
        .defaultIfEmpty(false)
        .flatMap(
            revogado -> {
              if (revogado) {
                metricas.counter("gateway_tokens_revogados_total").increment();
                exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                exchange
                    .getResponse()
                    .getHeaders()
                    .add(
                        "WWW-Authenticate",
                        "Bearer error=\"invalid_token\", error_description=\"sessao revogada\"");
                return exchange.getResponse().setComplete();
              }
              return chain.filter(exchange);
            });
  }

  @Override
  public int getOrder() {
    return -100;
  }
}
