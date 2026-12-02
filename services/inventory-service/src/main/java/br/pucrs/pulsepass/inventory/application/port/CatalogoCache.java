package br.pucrs.pulsepass.inventory.application.port;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Cache de leitura do catálogo e do mapa (RNF09). O banco continua sendo a fonte da verdade: o
 * cache nunca decide posse de assento (ADR-002). Falha do cache degrada para leitura no banco.
 */
public interface CatalogoCache {

  /** Cache-aside: devolve o valor em cache ou calcula, guarda com TTL e devolve. */
  <T> T obter(String chave, Duration ttl, Class<T> tipo, Supplier<T> calcular);

  /** Remove chaves por prefixo (ex.: {@code inv:catalogo:}). */
  void invalidarPrefixo(String prefixo);

  void invalidar(String chave);

  /** Lê diretamente (usado em testes). */
  <T> Optional<T> ler(String chave, Class<T> tipo);
}
