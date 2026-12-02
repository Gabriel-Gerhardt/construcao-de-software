package br.pucrs.pulsepass.commons.events;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/**
 * Gerador de UUID versão 7 (RFC 9562): 48 bits de milissegundos Unix seguidos de bits aleatórios.
 * Ordenável por tempo, usado como identificador de entidades e de eventos (documento 2, seção 2.1).
 */
public final class UuidV7 {

  private static final SecureRandom RANDOM = new SecureRandom();

  private UuidV7() {}

  public static UUID gerar() {
    return gerar(Clock.systemUTC());
  }

  public static UUID gerar(Clock clock) {
    long millis = clock.millis();
    long randA = RANDOM.nextInt(1 << 12);
    long msb = (millis & 0xFFFFFFFFFFFFL) << 16 | 0x7000L | randA;
    long lsb = RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL | 0x8000000000000000L;
    return new UUID(msb, lsb);
  }

  /** Extrai o instante (milissegundos Unix) gravado em um UUID v7. */
  public static long timestampMillis(UUID uuid) {
    if (uuid.version() != 7) {
      throw new IllegalArgumentException("Não é um UUID v7: " + uuid);
    }
    return uuid.getMostSignificantBits() >>> 16;
  }
}
