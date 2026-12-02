package br.pucrs.pulsepass.iam.adapters.out.redis;

import br.pucrs.pulsepass.iam.application.port.Portas.LoginPendente;
import br.pucrs.pulsepass.iam.application.port.Portas.SessaoGuardada;
import br.pucrs.pulsepass.iam.application.port.Portas.SessaoStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Chaves Redis do IAM (documento 2, tabela de chaves; ADR-004). Todas sob {@code iam:*}, prefixo
 * que a ACL do Redis libera para o IAM.
 *
 * <ul>
 *   <li>{@code iam:login:{state}}: verificador PKCE, 5 min
 *   <li>{@code iam:sessao:{id}}: sessão com refresh cifrado, até 8 h
 *   <li>{@code iam:familia:{familia}}: conjunto de identificadores da família
 *   <li>{@code iam:sessao-usada:{id}}: família e instante da troca, 8 h
 *   <li>{@code iam:revogado:{sid}} e {@code iam:revogado-usuario:{id}}: lidos pelo Gateway
 * </ul>
 */
@Component
public class RedisSessaoStore implements SessaoStore {

  private final StringRedisTemplate redis;
  private final ObjectMapper mapper;

  public RedisSessaoStore(StringRedisTemplate redis, ObjectMapper mapper) {
    this.redis = redis;
    this.mapper = mapper;
  }

  @Override
  public void guardarLogin(String state, LoginPendente l, Duration ttl) {
    redis.opsForValue().set("iam:login:" + state, json(l), ttl);
  }

  @Override
  public Optional<LoginPendente> consumirLogin(String state) {
    return Optional.ofNullable(redis.opsForValue().getAndDelete("iam:login:" + state))
        .map(v -> ler(v, LoginPendente.class));
  }

  @Override
  public void guardar(SessaoGuardada s, Duration ttl) {
    redis.opsForValue().set("iam:sessao:" + s.id(), json(s), ttl);
    String familia = "iam:familia:" + s.familia();
    redis.opsForSet().add(familia, s.id());
    redis.expire(familia, ttl.plusMinutes(1));
  }

  @Override
  public Optional<SessaoGuardada> consumir(String id) {
    return Optional.ofNullable(redis.opsForValue().getAndDelete("iam:sessao:" + id))
        .map(v -> ler(v, SessaoGuardada.class));
  }

  @Override
  public void marcarUsada(String id, String familia, UUID usuarioId, Instant quando, Duration ttl) {
    redis
        .opsForValue()
        .set("iam:sessao-usada:" + id, json(new UsoAnterior(familia, usuarioId, quando)), ttl);
  }

  @Override
  public Optional<UsoAnterior> usada(String id) {
    return Optional.ofNullable(redis.opsForValue().get("iam:sessao-usada:" + id))
        .map(v -> ler(v, UsoAnterior.class));
  }

  @Override
  public Set<String> revogarFamilia(String familia) {
    String chave = "iam:familia:" + familia;
    Set<String> ids = redis.opsForSet().members(chave);
    Set<String> sids = new HashSet<>();
    if (ids != null) {
      for (String id : ids) {
        consumir(id).map(SessaoGuardada::sid).ifPresent(sids::add);
      }
    }
    redis.delete(chave);
    return sids;
  }

  @Override
  public void revogarSid(String sid, Duration ttl) {
    redis.opsForValue().set("iam:revogado:" + sid, "1", ttl.plusSeconds(30));
  }

  @Override
  public void revogarTokensDoUsuario(UUID usuarioId, Instant desde, Duration ttl) {
    redis
        .opsForValue()
        .set(
            "iam:revogado-usuario:" + usuarioId,
            Long.toString(desde.getEpochSecond()),
            ttl.plusSeconds(30));
  }

  private String json(Object o) {
    try {
      return mapper.writeValueAsString(o);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private <T> T ler(String v, Class<T> tipo) {
    try {
      return mapper.readValue(v, tipo);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Valor corrompido no Redis", e);
    }
  }
}
