package br.pucrs.pulsepass.inventory.adapters.out.cache;

import br.pucrs.pulsepass.inventory.application.port.CatalogoCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Cache do catálogo no Redis (chaves {@code inv:catalogo:*} e {@code inv:mapa:*}). Se o Redis
 * falhar, a leitura vai direto ao banco: o cache acelera, mas não é requisito de correção.
 */
@Component
public class RedisCatalogoCache implements CatalogoCache {

  private static final Logger LOG = LoggerFactory.getLogger(RedisCatalogoCache.class);

  private final StringRedisTemplate redis;
  private final ObjectMapper mapper;
  private final Counter acertos;
  private final Counter falhas;

  public RedisCatalogoCache(
      StringRedisTemplate redis, ObjectMapper mapper, MeterRegistry registry) {
    this.redis = redis;
    this.mapper = mapper;
    this.acertos = registry.counter("catalogo_cache_total", "resultado", "acerto");
    this.falhas = registry.counter("catalogo_cache_total", "resultado", "falta");
  }

  @Override
  public <T> T obter(String chave, Duration ttl, Class<T> tipo, Supplier<T> calcular) {
    Optional<T> emCache = ler(chave, tipo);
    if (emCache.isPresent()) {
      acertos.increment();
      return emCache.get();
    }
    falhas.increment();
    T valor = calcular.get();
    if (valor != null) {
      try {
        redis.opsForValue().set(chave, mapper.writeValueAsString(valor), ttl);
      } catch (Exception e) {
        LOG.debug("Falha ao gravar cache {}: {}", chave, e.getMessage());
      }
    }
    return valor;
  }

  @Override
  public <T> Optional<T> ler(String chave, Class<T> tipo) {
    try {
      String json = redis.opsForValue().get(chave);
      return json == null ? Optional.empty() : Optional.of(mapper.readValue(json, tipo));
    } catch (Exception e) {
      LOG.debug("Cache indisponível para {}: {}", chave, e.getMessage());
      return Optional.empty();
    }
  }

  @Override
  public void invalidarPrefixo(String prefixo) {
    try {
      Set<String> chaves = new HashSet<>();
      try (Cursor<String> c =
          redis.scan(ScanOptions.scanOptions().match(prefixo + "*").count(500).build())) {
        c.forEachRemaining(chaves::add);
      }
      if (!chaves.isEmpty()) {
        redis.delete(chaves);
      }
    } catch (Exception e) {
      LOG.warn("Falha ao invalidar cache {}*: {}", prefixo, e.getMessage());
    }
  }

  @Override
  public void invalidar(String chave) {
    try {
      redis.delete(chave);
    } catch (Exception e) {
      LOG.warn("Falha ao invalidar cache {}: {}", chave, e.getMessage());
    }
  }
}
