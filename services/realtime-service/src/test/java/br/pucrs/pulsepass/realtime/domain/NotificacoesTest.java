package br.pucrs.pulsepass.realtime.domain;

import static org.assertj.core.api.Assertions.assertThat;

import br.pucrs.pulsepass.realtime.domain.Notificacoes.EstadoAssento;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Mapeamento de eventos para a tela (US20, US28) e regras de assinatura. */
class NotificacoesTest {

  @ParameterizedTest
  @CsvSource({
    "ReservaCriada,RESERVADO",
    "ReservaConfirmada,VENDIDO",
    "ReservaExpirada,DISPONIVEL",
    "ReservaLiberada,DISPONIVEL"
  })
  void estadoDoAssento(String tipo, EstadoAssento esperado) {
    assertThat(Notificacoes.estadoApos(tipo)).contains(esperado);
  }

  @Test
  void tiposQueNaoMudamOMapa() {
    assertThat(Notificacoes.estadoApos("PedidoReservado")).isEmpty();
    assertThat(Notificacoes.estadoApos(null)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "PedidoReservado",
        "PagamentoIniciado",
        "PagamentoRecusado",
        "PagamentoConfirmado",
        "PedidoExpirado",
        "EstornoSolicitado"
      })
  void avisosAoComprador(String tipo) {
    assertThat(Notificacoes.avisaComprador(tipo)).isTrue();
  }

  @Test
  void avisosAoTitular() {
    assertThat(Notificacoes.avisaTitular("IngressoEmitido")).isTrue();
    assertThat(Notificacoes.avisaTitular("IngressoUtilizado")).isFalse();
    assertThat(Notificacoes.avisaComprador("ReservaCriada")).isFalse();
  }

  @Test
  void mapaEhPublicoFilaPessoalExigeLogin() {
    String mapa = "/topic/eventos/0193e0aa-0000-7000-8000-000000000001/assentos";
    assertThat(Notificacoes.podeAssinar(mapa, false)).isTrue();
    assertThat(Notificacoes.podeAssinar("/user/queue/pedidos", false)).isFalse();
    assertThat(Notificacoes.podeAssinar("/user/queue/pedidos", true)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/topic/eventos/x/assentos",
        "/topic/eventos/#",
        "/queue/pedidos",
        "/user/outro/queue/pedidos",
        "/topic/admin"
      })
  void destinosNegados(String destino) {
    assertThat(Notificacoes.podeAssinar(destino, true)).isFalse();
  }

  @Test
  void destinoNulo() {
    assertThat(Notificacoes.podeAssinar(null, true)).isFalse();
  }
}
