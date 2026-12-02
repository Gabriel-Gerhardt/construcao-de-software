package br.pucrs.pulsepass.checkout.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.checkout.domain.Pagamento.Estado;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.Decisao;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.EstadoRegistro;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.Registro;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class IdempotenciaEPagamentoTest {

  static final Instant AGORA = Instant.parse("2026-11-04T23:09:58Z");

  private Registro registro(String hash, EstadoRegistro e, long segundosAtras) {
    Instant criado = AGORA.minusSeconds(segundosAtras);
    return new Registro(hash, e, criado, criado.plus(PoliticaIdempotencia.RETENCAO));
  }

  @Test
  void chaveNovaProcessa() {
    assertThat(PoliticaIdempotencia.decidir(null, "h1", AGORA)).isEqualTo(Decisao.PROCESSAR);
  }

  @Test
  void mesmaChaveConcluidaDevolveRespostaGuardada() {
    assertThat(
            PoliticaIdempotencia.decidir(registro("h1", EstadoRegistro.CONCLUIDA, 5), "h1", AGORA))
        .isEqualTo(Decisao.REPETIR_RESPOSTA);
  }

  @Test
  void mesmaChaveEmAndamentoResponde409() {
    assertThat(
            PoliticaIdempotencia.decidir(
                registro("h1", EstadoRegistro.EM_ANDAMENTO, 1), "h1", AGORA))
        .isEqualTo(Decisao.EM_PROCESSAMENTO);
  }

  @Test
  void mesmaChaveComOutroCorpoResponde422() {
    assertThat(
            PoliticaIdempotencia.decidir(registro("h1", EstadoRegistro.CONCLUIDA, 1), "h2", AGORA))
        .isEqualTo(Decisao.CORPO_DIFERENTE);
    assertThat(
            PoliticaIdempotencia.decidir(
                registro("h1", EstadoRegistro.EM_ANDAMENTO, 1), "h2", AGORA))
        .isEqualTo(Decisao.CORPO_DIFERENTE);
  }

  @Test
  void emAndamentoHaMaisDe30sRetoma() {
    assertThat(
            PoliticaIdempotencia.decidir(
                registro("h1", EstadoRegistro.EM_ANDAMENTO, 30), "h1", AGORA))
        .isEqualTo(Decisao.RETOMAR);
    assertThat(
            PoliticaIdempotencia.decidir(
                registro("h1", EstadoRegistro.EM_ANDAMENTO, 29), "h1", AGORA))
        .isEqualTo(Decisao.EM_PROCESSAMENTO);
  }

  @Test
  void registroCom24hOuMaisEhIgnorado() {
    assertThat(
            PoliticaIdempotencia.decidir(
                registro("h1", EstadoRegistro.CONCLUIDA, 86_400), "h2", AGORA))
        .isEqualTo(Decisao.PROCESSAR);
  }

  @Test
  void hashObrigatorio() {
    assertThatThrownBy(() -> PoliticaIdempotencia.decidir(null, " ", AGORA))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> PoliticaIdempotencia.decidir(null, null, AGORA))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void somenteRespostasSem5xxSaoGuardadas() {
    assertThat(PoliticaIdempotencia.guardarResposta(200)).isTrue();
    assertThat(PoliticaIdempotencia.guardarResposta(402)).isTrue();
    assertThat(PoliticaIdempotencia.guardarResposta(499)).isTrue();
    assertThat(PoliticaIdempotencia.guardarResposta(500)).isFalse();
    assertThat(PoliticaIdempotencia.guardarResposta(503)).isFalse();
  }

  @Test
  void formatoDaChave() {
    assertThat(PoliticaIdempotencia.chaveValida(UUID.randomUUID().toString())).isTrue();
    assertThat(PoliticaIdempotencia.chaveValida("12345678")).isTrue();
    assertThat(PoliticaIdempotencia.chaveValida("1234567")).isFalse();
    assertThat(PoliticaIdempotencia.chaveValida("a".repeat(129))).isFalse();
    assertThat(PoliticaIdempotencia.chaveValida("com espaco 1")).isFalse();
    assertThat(PoliticaIdempotencia.chaveValida("acentuação1")).isFalse();
    assertThat(PoliticaIdempotencia.chaveValida(null)).isFalse();
  }

  @Test
  void transicoesDoPagamento() {
    UUID id = UUID.randomUUID();
    Pagamento p = new Pagamento(id, UUID.randomUUID(), Estado.AUTORIZANDO, 1000, null);
    Pagamento autorizado = p.mudarPara(Estado.AUTORIZADO, "SIM-1");
    assertThat(autorizado.referencia()).isEqualTo("SIM-1");
    Pagamento capturado = autorizado.mudarPara(Estado.CAPTURADO, null);
    assertThat(capturado.referencia()).isEqualTo("SIM-1");
    assertThat(capturado.mudarPara(Estado.ESTORNO_SOLICITADO, null).estado())
        .isEqualTo(Estado.ESTORNO_SOLICITADO);
    assertThatThrownBy(() -> capturado.mudarPara(Estado.AUTORIZADO, null))
        .isInstanceOf(IllegalStateException.class);
    assertThat(Estado.AUTORIZANDO.podeIrPara(Estado.RECUSADO)).isTrue();
    assertThat(Estado.AUTORIZANDO.podeIrPara(Estado.CANCELADO)).isTrue();
    assertThat(Estado.AUTORIZANDO.podeIrPara(Estado.CAPTURADO)).isFalse();
    assertThat(Estado.AUTORIZADO.podeIrPara(Estado.CANCELADO)).isTrue();
    assertThat(Estado.AUTORIZADO.podeIrPara(Estado.RECUSADO)).isFalse();
    assertThat(Estado.CAPTURADO.podeIrPara(Estado.CANCELADO)).isFalse();
    assertThat(Estado.RECUSADO.podeIrPara(Estado.AUTORIZADO)).isFalse();
    assertThat(Estado.CANCELADO.podeIrPara(Estado.AUTORIZADO)).isFalse();
    assertThat(Estado.ESTORNO_SOLICITADO.podeIrPara(Estado.CAPTURADO)).isFalse();
  }

  @Test
  void validacoesDoPagamento() {
    UUID p = UUID.randomUUID();
    assertThatThrownBy(() -> new Pagamento(null, p, Estado.AUTORIZANDO, 1, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Pagamento(UUID.randomUUID(), null, Estado.AUTORIZANDO, 1, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Pagamento(UUID.randomUUID(), p, null, 1, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Pagamento(UUID.randomUUID(), p, Estado.AUTORIZANDO, 0, null))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
