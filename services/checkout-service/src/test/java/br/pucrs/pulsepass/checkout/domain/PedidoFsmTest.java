package br.pucrs.pulsepass.checkout.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.checkout.domain.Pedido.Estado;
import br.pucrs.pulsepass.checkout.domain.Pedido.Motivo;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** FSM do pedido (RNF04: 100% das transições inválidas rejeitadas; US21, US24). */
class PedidoFsmTest {

  static final Instant T0 = Instant.parse("2026-11-04T20:00:00Z");
  static final Instant EXPIRA = T0.plusSeconds(600);
  static final UUID COMPRADOR = UUID.randomUUID();

  static Pedido criado() {
    return Pedido.criar(UUID.randomUUID(), COMPRADOR, UUID.randomUUID(), 2);
  }

  static List<Pedido.Item> itens() {
    return List.of(
        new Pedido.Item(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 15000, "A-1"),
        new Pedido.Item(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 10000, "A-2"));
  }

  static Pedido reservado() {
    Pedido p = criado();
    p.reservar(UUID.randomUUID(), EXPIRA, itens());
    return p;
  }

  static Pedido aguardando() {
    Pedido p = reservado();
    p.iniciarPagamento(T0.plusSeconds(60));
    return p;
  }

  static Pedido pago() {
    Pedido p = aguardando();
    p.confirmarPagamento();
    return p;
  }

  static Pedido expirado() {
    Pedido p = reservado();
    p.expirar(Motivo.TIMEOUT);
    return p;
  }

  @Nested
  class CaminhoFeliz {

    @Test
    void criadoReservadoAguardandoPago() {
      Pedido p = criado();
      assertThat(p.estado()).isEqualTo(Estado.CRIADO);
      assertThat(p.versao()).isZero();
      assertThat(p.itens()).isEmpty();

      UUID reserva = UUID.randomUUID();
      p.reservar(reserva, EXPIRA, itens());
      assertThat(p.estado()).isEqualTo(Estado.RESERVADO);
      assertThat(p.reservaId()).isEqualTo(reserva);
      assertThat(p.expiraEm()).isEqualTo(EXPIRA);
      assertThat(p.totalCentavos()).isEqualTo(25000);
      assertThat(p.itens()).hasSize(2);

      p.iniciarPagamento(T0.plusSeconds(599));
      assertThat(p.estado()).isEqualTo(Estado.AGUARDANDO);

      p.confirmarPagamento();
      assertThat(p.estado()).isEqualTo(Estado.PAGO);
      assertThat(p.motivo()).isNull();
      assertThat(p.versao()).isEqualTo(3);
      assertThat(p.estado().finalizado()).isTrue();
    }

    @Test
    void dadosDoPedido() {
      Pedido p = reservado();
      assertThat(p.pertenceA(COMPRADOR)).isTrue();
      assertThat(p.pertenceA(UUID.randomUUID())).isFalse();
      assertThat(p.compradorId()).isEqualTo(COMPRADOR);
      assertThat(p.eventoId()).isNotNull();
      assertThat(p.id()).isNotNull();
      assertThat(p.dentroDoPrazo(T0)).isTrue();
      assertThat(p.dentroDoPrazo(EXPIRA)).isFalse();
      assertThat(criado().dentroDoPrazo(T0)).isFalse();
    }
  }

  @Nested
  class Expiracao {

    @Test
    void criadoExpiraPorFalhaDeReserva() {
      Pedido p = criado();
      p.expirar(Motivo.FALHA_RESERVA);
      assertThat(p.estado()).isEqualTo(Estado.EXPIRADO);
      assertThat(p.motivo()).isEqualTo(Motivo.FALHA_RESERVA);
    }

    @Test
    void reservadoExpiraPorTimeoutOuCancelamento() {
      Pedido a = reservado();
      a.expirar(Motivo.TIMEOUT);
      assertThat(a.motivo()).isEqualTo(Motivo.TIMEOUT);
      Pedido b = reservado();
      b.expirar(Motivo.CANCELADO_USUARIO);
      assertThat(b.motivo()).isEqualTo(Motivo.CANCELADO_USUARIO);
    }

    @Test
    void aguardandoExpiraPorTimeoutOuPagamentoTardio() {
      Pedido a = aguardando();
      a.expirar(Motivo.TIMEOUT);
      assertThat(a.estado()).isEqualTo(Estado.EXPIRADO);
      Pedido b = aguardando();
      b.expirar(Motivo.PAGAMENTO_TARDIO);
      assertThat(b.motivo()).isEqualTo(Motivo.PAGAMENTO_TARDIO);
    }

    @Test
    void criadoPodeExpirarPorTimeoutECancelamento() {
      Pedido a = criado();
      a.expirar(Motivo.TIMEOUT);
      assertThat(a.estado()).isEqualTo(Estado.EXPIRADO);
      Pedido b = criado();
      b.expirar(Motivo.CANCELADO_USUARIO);
      assertThat(b.estado()).isEqualTo(Estado.EXPIRADO);
    }

    @Test
    void motivosIncompativeisComOEstadoSaoRejeitados() {
      assertThatThrownBy(() -> reservado().expirar(Motivo.FALHA_RESERVA))
          .isInstanceOf(TransicaoInvalidaException.class);
      assertThatThrownBy(() -> reservado().expirar(Motivo.PAGAMENTO_TARDIO))
          .isInstanceOf(TransicaoInvalidaException.class);
      assertThatThrownBy(() -> aguardando().expirar(Motivo.CANCELADO_USUARIO))
          .isInstanceOf(TransicaoInvalidaException.class);
      assertThatThrownBy(() -> aguardando().expirar(Motivo.FALHA_RESERVA))
          .isInstanceOf(TransicaoInvalidaException.class);
      assertThatThrownBy(() -> criado().expirar(Motivo.PAGAMENTO_TARDIO))
          .isInstanceOf(TransicaoInvalidaException.class);
      assertThatThrownBy(() -> criado().expirar(null)).isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Nested
  class Recusa {

    @Test
    void recusaNoPrazoVoltaParaReservadoMantendoOPrazo() {
      Pedido p = aguardando();
      p.registrarRecusa(T0.plusSeconds(120));
      assertThat(p.estado()).isEqualTo(Estado.RESERVADO);
      assertThat(p.expiraEm()).isEqualTo(EXPIRA);
      p.iniciarPagamento(T0.plusSeconds(130)); // pode tentar de novo
      assertThat(p.estado()).isEqualTo(Estado.AGUARDANDO);
    }

    @Test
    void recusaForaDoPrazoExpira() {
      Pedido p = aguardando();
      p.registrarRecusa(EXPIRA);
      assertThat(p.estado()).isEqualTo(Estado.EXPIRADO);
      assertThat(p.motivo()).isEqualTo(Motivo.TIMEOUT);
    }

    @Test
    void pagamentoForaDoPrazoEhRecusadoLocalmente() {
      Pedido p = reservado();
      assertThatThrownBy(() -> p.iniciarPagamento(EXPIRA))
          .isInstanceOf(PrazoEsgotadoException.class);
      assertThat(p.estado()).isEqualTo(Estado.RESERVADO);
    }
  }

  @Nested
  class TransicoesInvalidas {

    @ParameterizedTest
    @EnumSource(
        value = Estado.class,
        names = {"RESERVADO", "AGUARDANDO", "PAGO", "EXPIRADO"})
    void reservarSoDeCriado(Estado origem) {
      assertThatThrownBy(() -> em(origem).reservar(UUID.randomUUID(), EXPIRA, itens()))
          .isInstanceOf(TransicaoInvalidaException.class);
    }

    @ParameterizedTest
    @EnumSource(
        value = Estado.class,
        names = {"CRIADO", "AGUARDANDO", "PAGO", "EXPIRADO"})
    void iniciarPagamentoSoDeReservado(Estado origem) {
      assertThatThrownBy(() -> em(origem).iniciarPagamento(T0))
          .isInstanceOf(TransicaoInvalidaException.class);
    }

    @ParameterizedTest
    @EnumSource(
        value = Estado.class,
        names = {"CRIADO", "RESERVADO", "PAGO", "EXPIRADO"})
    void confirmarSoDeAguardando(Estado origem) {
      assertThatThrownBy(() -> em(origem).confirmarPagamento())
          .isInstanceOf(TransicaoInvalidaException.class);
    }

    @ParameterizedTest
    @EnumSource(
        value = Estado.class,
        names = {"CRIADO", "RESERVADO", "PAGO", "EXPIRADO"})
    void recusaSoDeAguardando(Estado origem) {
      assertThatThrownBy(() -> em(origem).registrarRecusa(T0))
          .isInstanceOf(TransicaoInvalidaException.class);
    }

    @ParameterizedTest
    @EnumSource(Motivo.class)
    void pagoNuncaExpira(Motivo motivo) {
      Pedido p = pago();
      assertThatThrownBy(() -> p.expirar(motivo))
          .isInstanceOf(TransicaoInvalidaException.class)
          .satisfies(
              e -> {
                TransicaoInvalidaException t = (TransicaoInvalidaException) e;
                assertThat(t.de()).isEqualTo(Estado.PAGO);
                assertThat(t.para()).isEqualTo(Estado.EXPIRADO);
              });
      assertThat(p.estado()).isEqualTo(Estado.PAGO);
    }

    @ParameterizedTest
    @EnumSource(Motivo.class)
    void expiradoNuncaVoltaNemExpiraDeNovo(Motivo motivo) {
      Pedido p = expirado();
      assertThatThrownBy(() -> p.expirar(motivo)).isInstanceOf(TransicaoInvalidaException.class);
      assertThatThrownBy(p::confirmarPagamento).isInstanceOf(TransicaoInvalidaException.class);
      assertThat(p.estado()).isEqualTo(Estado.EXPIRADO);
    }

    @Test
    void transicaoInvalidaNaoAlteraVersao() {
      Pedido p = pago();
      long v = p.versao();
      tentar(x -> x.expirar(Motivo.TIMEOUT), p);
      assertThat(p.versao()).isEqualTo(v);
    }

    private void tentar(Consumer<Pedido> acao, Pedido p) {
      try {
        acao.accept(p);
      } catch (TransicaoInvalidaException ignorado) {
        // esperado
      }
    }

    private Pedido em(Estado e) {
      return switch (e) {
        case CRIADO -> criado();
        case RESERVADO -> reservado();
        case AGUARDANDO -> aguardando();
        case PAGO -> pago();
        case EXPIRADO -> expirado();
      };
    }
  }

  @Nested
  class Validacoes {

    @Test
    void quantidadeDeAssentos() {
      assertThatThrownBy(() -> Pedido.criar(UUID.randomUUID(), COMPRADOR, UUID.randomUUID(), 0))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> Pedido.criar(UUID.randomUUID(), COMPRADOR, UUID.randomUUID(), 7))
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(Pedido.criar(UUID.randomUUID(), COMPRADOR, UUID.randomUUID(), 6).estado())
          .isEqualTo(Estado.CRIADO);
    }

    @Test
    void camposObrigatorios() {
      assertThatThrownBy(
              () ->
                  new Pedido(
                      null,
                      COMPRADOR,
                      UUID.randomUUID(),
                      null,
                      Estado.CRIADO,
                      null,
                      0,
                      null,
                      0,
                      null))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(
              () ->
                  new Pedido(
                      UUID.randomUUID(),
                      null,
                      UUID.randomUUID(),
                      null,
                      Estado.CRIADO,
                      null,
                      0,
                      null,
                      0,
                      null))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(
              () ->
                  new Pedido(
                      UUID.randomUUID(),
                      COMPRADOR,
                      null,
                      null,
                      Estado.CRIADO,
                      null,
                      0,
                      null,
                      0,
                      null))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(
              () ->
                  new Pedido(
                      UUID.randomUUID(),
                      COMPRADOR,
                      UUID.randomUUID(),
                      null,
                      null,
                      null,
                      0,
                      null,
                      0,
                      null))
          .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reservaExigeDados() {
      assertThatThrownBy(() -> criado().reservar(null, EXPIRA, itens()))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> criado().reservar(UUID.randomUUID(), null, itens()))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> criado().reservar(UUID.randomUUID(), EXPIRA, List.of()))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> criado().reservar(UUID.randomUUID(), EXPIRA, null))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }
}
