package br.pucrs.pulsepass.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.payment.domain.Gateway.Estado;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GatewayTest {

  private final Gateway gateway = new Gateway();

  @Test
  void autorizacaoEhIdempotentePeloPagamentoId() {
    UUID id = UUID.randomUUID();
    var a = gateway.autorizar(id, 1000, "4242");
    var b = gateway.autorizar(id, 9999, "0002");
    assertThat(a).isEqualTo(b);
    assertThat(a.estado()).isEqualTo(Estado.AUTORIZADO);
  }

  @Test
  void cartaoFinal0002Recusa() {
    assertThat(gateway.autorizar(UUID.randomUUID(), 1000, "0002").estado())
        .isEqualTo(Estado.RECUSADO);
  }

  @Test
  void modoRecusarTudo() {
    gateway.alterarModo(Gateway.Modo.RECUSAR_TUDO);
    assertThat(gateway.modo()).isEqualTo(Gateway.Modo.RECUSAR_TUDO);
    assertThat(gateway.autorizar(UUID.randomUUID(), 1000, "4242").estado())
        .isEqualTo(Estado.RECUSADO);
  }

  @Test
  void capturaECancelamento() {
    UUID id = UUID.randomUUID();
    gateway.autorizar(id, 500, "4242");
    assertThat(gateway.capturar(id).estado()).isEqualTo(Estado.CAPTURADO);
    assertThat(gateway.capturar(id).estado()).isEqualTo(Estado.CAPTURADO);
    assertThat(gateway.cancelar(id).estado()).isEqualTo(Estado.CANCELADO);
    assertThat(gateway.consultar(id).estado()).isEqualTo(Estado.CANCELADO);
    assertThatThrownBy(() -> gateway.capturar(id)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void recusadoNaoCapturaENemCancelaMudandoEstado() {
    UUID id = UUID.randomUUID();
    gateway.autorizar(id, 500, "0002");
    assertThatThrownBy(() -> gateway.capturar(id)).isInstanceOf(IllegalStateException.class);
    assertThat(gateway.cancelar(id).estado()).isEqualTo(Estado.RECUSADO);
  }

  @Test
  void operacoesSobreAutorizacaoInexistente() {
    UUID id = UUID.randomUUID();
    assertThatThrownBy(() -> gateway.capturar(id)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> gateway.cancelar(id)).isInstanceOf(IllegalStateException.class);
    assertThat(gateway.consultar(id)).isNull();
    assertThatThrownBy(() -> gateway.autorizar(id, 0, "1"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
