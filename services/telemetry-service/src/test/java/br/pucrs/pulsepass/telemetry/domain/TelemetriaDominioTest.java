package br.pucrs.pulsepass.telemetry.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.telemetry.domain.Contabilizacao.Incremento;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Contabilização do funil (US34, US36) e validação do lote de navegação. */
class TelemetriaDominioTest {

  @Test
  void cadaTipoIncrementaSuaEtapa() {
    assertThat(Contabilizacao.de("EventoVisualizado", 0, 0).visualizacoes()).isEqualTo(1);
    assertThat(Contabilizacao.de("CheckoutIniciado", 0, 0).checkouts()).isEqualTo(1);
    assertThat(Contabilizacao.de("ReservaCriada", 0, 0).reservas()).isEqualTo(1);
    assertThat(Contabilizacao.de("ReservaExpirada", 0, 0).expirados()).isEqualTo(1);
    assertThat(Contabilizacao.de("ReservaLiberada", 0, 0).liberadas()).isEqualTo(1);
    assertThat(Contabilizacao.de("IngressoUtilizado", 0, 0).checkins()).isEqualTo(1);
    Incremento pago = Contabilizacao.de("PagamentoConfirmado", 3, 45000);
    assertThat(pago.pagos()).isEqualTo(1);
    assertThat(pago.ingressos()).isEqualTo(3);
    assertThat(pago.receitaCentavos()).isEqualTo(45000);
  }

  @Test
  void valoresNegativosViramZero() {
    Incremento i = Contabilizacao.de("PagamentoConfirmado", -1, -10);
    assertThat(i.ingressos()).isZero();
    assertThat(i.receitaCentavos()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"PedidoExpirado", "ReservaConfirmada", "IngressoEmitido", "X"})
  void tiposForaDoFunilNaoContam(String tipo) {
    assertThat(Contabilizacao.de(tipo, 2, 100).vazio()).isTrue();
  }

  @Test
  void tipoNuloNaoConta() {
    assertThat(Contabilizacao.de(null, 0, 0)).isEqualTo(Incremento.NENHUM);
  }

  @Test
  void minutoTrunca() {
    assertThat(Contabilizacao.minuto(Instant.parse("2026-12-02T10:15:42.9Z")))
        .isEqualTo(Instant.parse("2026-12-02T10:15:00Z"));
  }

  @Test
  void funilCalculaTaxas() {
    Funil f = new Funil(200, 50, 20, 40, 1000);
    assertThat(f.taxaReserva()).isEqualTo(25.0);
    assertThat(f.taxaPagamento()).isEqualTo(40.0);
    assertThat(f.conversao()).isEqualTo(10.0);
    assertThat(f.ocupacao()).isEqualTo(4.0);
  }

  @Test
  void funilSemBaseDaZeroEPartesMaioresSaturamEm100() {
    Funil f = new Funil(0, 5, 0, 0, 0);
    assertThat(f.taxaReserva()).isZero();
    assertThat(f.ocupacao()).isZero();
    assertThat(new Funil(10, 30, 0, 0, 0).taxaReserva()).isEqualTo(100.0);
    assertThat(Funil.percentual(1, 3)).isEqualTo(33.3);
  }

  @Test
  void loteValido() {
    LoteNavegacao.validar(List.of("EventoVisualizado", "CheckoutIniciado"));
  }

  @Test
  void loteInvalido() {
    assertThatThrownBy(() -> LoteNavegacao.validar(null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LoteNavegacao.validar(List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LoteNavegacao.validar(Collections.nCopies(51, "EventoVisualizado")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LoteNavegacao.validar(List.of("PagamentoConfirmado")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("PagamentoConfirmado");
  }
}
