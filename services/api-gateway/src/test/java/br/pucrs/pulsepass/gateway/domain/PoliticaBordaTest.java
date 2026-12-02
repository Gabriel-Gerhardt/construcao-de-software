package br.pucrs.pulsepass.gateway.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Revogação (RNF19) e chave do limite de taxa (RNF04). */
class PoliticaBordaTest {

  final Instant iat = Instant.parse("2026-12-02T12:00:00Z");

  @Test
  void sidRevogadoSempreRecusa() {
    assertThat(PoliticaBorda.revogado(true, iat, null)).isTrue();
  }

  @Test
  void semRevogacaoPassa() {
    assertThat(PoliticaBorda.revogado(false, iat, null)).isFalse();
  }

  @Test
  void revogacaoDoUsuarioSoPegaTokensAnteriores() {
    long t = iat.getEpochSecond();
    assertThat(PoliticaBorda.revogado(false, iat, t + 1)).isTrue();
    assertThat(PoliticaBorda.revogado(false, iat, t)).isFalse();
    assertThat(PoliticaBorda.revogado(false, iat, t - 60)).isFalse();
    assertThat(PoliticaBorda.revogado(false, null, t)).isTrue();
  }

  @Test
  void chavePorUsuarioOuIp() {
    assertThat(PoliticaBorda.chaveLimite("abc", "1.2.3.4", "9.9.9.9")).isEqualTo("u:abc");
    assertThat(PoliticaBorda.chaveLimite(null, "1.2.3.4, 10.0.0.1", "9.9.9.9"))
        .isEqualTo("ip:1.2.3.4");
    assertThat(PoliticaBorda.chaveLimite(" ", null, "9.9.9.9")).isEqualTo("ip:9.9.9.9");
    assertThat(PoliticaBorda.chaveLimite(null, "", null)).isEqualTo("ip:desconhecido");
  }
}
