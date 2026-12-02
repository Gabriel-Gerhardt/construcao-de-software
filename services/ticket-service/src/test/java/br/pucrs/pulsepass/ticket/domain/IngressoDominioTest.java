package br.pucrs.pulsepass.ticket.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.ticket.domain.Validacao.EstadoIngresso;
import br.pucrs.pulsepass.ticket.domain.Validacao.Resultado;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** QR assinado (RNF22, I10) e regras de validação na portaria (US29). */
class IngressoDominioTest {

  static final byte[] SEMENTE = new byte[32];

  static {
    Arrays.fill(SEMENTE, (byte) 7);
  }

  final AssinadorEd25519 assinador = AssinadorEd25519.deSemente(SEMENTE);
  final UUID ingresso = UUID.randomUUID();
  final UUID evento = UUID.randomUUID();
  final Instant emitido = Instant.parse("2026-12-02T12:00:00.123Z");

  @Nested
  class Qr {

    @Test
    void assinaturaVerificaEIdaEVoltaDoTextoPreservaCampos() {
      QrIngresso qr = assinador.assinar(ingresso, evento, emitido);
      String texto = qr.conteudo();
      assertThat(texto).startsWith("PP1." + ingresso + "." + evento + ".");
      QrIngresso lido = QrIngresso.ler(texto);
      assertThat(lido.ingressoId()).isEqualTo(ingresso);
      assertThat(lido.eventoId()).isEqualTo(evento);
      assertThat(lido.emitidoEm()).isEqualTo(emitido);
      assertThat(assinador.verificar(lido)).isTrue();
    }

    @Test
    void mesmaSementeGeraChavesCompativeis() {
      QrIngresso qr = assinador.assinar(ingresso, evento, emitido);
      assertThat(AssinadorEd25519.deSemente(SEMENTE.clone()).verificar(qr)).isTrue();
    }

    @Test
    void outraChaveNaoVerifica() {
      byte[] outra = new byte[32];
      Arrays.fill(outra, (byte) 9);
      QrIngresso qr = AssinadorEd25519.deSemente(outra).assinar(ingresso, evento, emitido);
      assertThat(assinador.verificar(qr)).isFalse();
    }

    @Test
    void adulterarEventoOuCarimboInvalidaAssinatura() {
      QrIngresso qr = assinador.assinar(ingresso, evento, emitido);
      assertThat(
              assinador.verificar(
                  new QrIngresso(ingresso, UUID.randomUUID(), emitido, qr.assinatura())))
          .isFalse();
      assertThat(
              assinador.verificar(
                  new QrIngresso(ingresso, evento, emitido.plusMillis(1), qr.assinatura())))
          .isFalse();
      assertThat(
              assinador.verificar(
                  new QrIngresso(UUID.randomUUID(), evento, emitido, qr.assinatura())))
          .isFalse();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "abc",
          "PP2.a.b.c.d",
          "PP1.x.y.1.zz",
          "PP1.a.b.c",
          "PP1.00000000-0000-0000-0000-000000000000.00000000-0000-0000-0000-000000000000.x.AA"
        })
    void formatosInvalidosSaoRejeitados(String texto) {
      assertThatThrownBy(() -> QrIngresso.ler(texto)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void qrNuloRejeitado() {
      assertThatThrownBy(() -> QrIngresso.ler(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sementeDeTamanhoErradoRejeitada() {
      assertThatThrownBy(() -> AssinadorEd25519.deSemente(new byte[16]))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> AssinadorEd25519.deSemente(null))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Nested
  class Portaria {

    @Test
    void emitidoComTudoCertoPodeSerMarcado() {
      assertThat(Validacao.preChecar(true, evento, evento, true, EstadoIngresso.EMITIDO)).isNull();
      assertThat(Validacao.preChecar(true, evento, null, true, EstadoIngresso.EMITIDO)).isNull();
    }

    @Test
    void assinaturaInvalidaOuInexistenteEhVermelho() {
      assertThat(Validacao.preChecar(false, evento, evento, true, EstadoIngresso.EMITIDO))
          .isEqualTo(Resultado.INVALIDO);
      assertThat(Validacao.preChecar(true, evento, evento, true, null))
          .isEqualTo(Resultado.INVALIDO);
    }

    @Test
    void operadorSemVinculoNaoAutorizado() {
      assertThat(Validacao.preChecar(true, evento, evento, false, EstadoIngresso.EMITIDO))
          .isEqualTo(Resultado.NAO_AUTORIZADO);
    }

    @Test
    void ingressoDeOutroEventoEhInvalido() {
      assertThat(Validacao.preChecar(true, evento, UUID.randomUUID(), true, EstadoIngresso.EMITIDO))
          .isEqualTo(Resultado.INVALIDO);
    }

    @Test
    void jaUtilizadoEhAmareloEPendenteEhInvalido() {
      assertThat(Validacao.preChecar(true, evento, evento, true, EstadoIngresso.UTILIZADO))
          .isEqualTo(Resultado.JA_UTILIZADO);
      assertThat(Validacao.preChecar(true, evento, evento, true, EstadoIngresso.PENDENTE))
          .isEqualTo(Resultado.INVALIDO);
    }

    @Test
    void codigoTemDezCaracteresHexMaiusculos() {
      String c = Validacao.codigo(UUID.fromString("0190f3b2-1c2d-7e8f-9a0b-1c2d3e4f5a6b"));
      assertThat(c).isEqualTo("2D3E4F5A6B").hasSize(10);
    }
  }
}
