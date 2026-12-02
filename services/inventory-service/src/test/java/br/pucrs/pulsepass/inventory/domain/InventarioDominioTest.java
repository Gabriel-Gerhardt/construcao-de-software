package br.pucrs.pulsepass.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.inventory.domain.PoliticaReserva.EstadoReserva;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class InventarioDominioTest {

  private static final Instant AGORA = Instant.parse("2026-11-20T12:00:00Z");
  private static final UUID ORG = UUID.randomUUID();

  @Nested
  class EventoTest {

    @Test
    void novoEventoNasceEmRascunhoEPertenceAoOrganizador() {
      Evento e =
          Evento.novo(UUID.randomUUID(), ORG, "  Festival  ", AGORA.plusSeconds(3600), AGORA);
      assertThat(e.estado()).isEqualTo(Evento.Estado.RASCUNHO);
      assertThat(e.nome()).isEqualTo("Festival");
      assertThat(e.pertenceA(ORG)).isTrue();
      assertThat(e.pertenceA(UUID.randomUUID())).isFalse();
      assertThat(e.aceitaReservas()).isFalse();
      assertThat(e.organizadorId()).isEqualTo(ORG);
      assertThat(e.inicio()).isEqualTo(AGORA.plusSeconds(3600));
      assertThat(e.id()).isNotNull();
    }

    @Test
    void eventoNoPassadoOuSemDadosEhRejeitado() {
      assertThatThrownBy(() -> Evento.novo(UUID.randomUUID(), ORG, "X", AGORA, AGORA))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Evento(null, ORG, "X", AGORA, null))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Evento(UUID.randomUUID(), ORG, " ", AGORA, null))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Evento(UUID.randomUUID(), ORG, "X", null, null))
          .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void publicacaoExigeMapaELote() {
      Evento e = rascunho();
      assertThatThrownBy(() -> e.publicar(0, 1))
          .isInstanceOf(RegraVioladaException.class)
          .extracting(x -> ((RegraVioladaException) x).codigo())
          .isEqualTo("SEM_MAPA");
      assertThatThrownBy(() -> e.publicar(1, 0))
          .extracting(x -> ((RegraVioladaException) x).codigo())
          .isEqualTo("SEM_LOTE");
      e.publicar(1, 1);
      assertThat(e.estado()).isEqualTo(Evento.Estado.PUBLICADO);
      assertThat(e.aceitaReservas()).isTrue();
      assertThatThrownBy(() -> e.publicar(1, 1)).isInstanceOf(RegraVioladaException.class);
      assertThatThrownBy(e::exigirEditavel).isInstanceOf(RegraVioladaException.class);
    }

    @Test
    void encerramentoSoDePublicado() {
      Evento e = rascunho();
      e.exigirEditavel();
      assertThatThrownBy(e::encerrar).isInstanceOf(RegraVioladaException.class);
      e.publicar(1, 1);
      e.encerrar();
      assertThat(e.estado()).isEqualTo(Evento.Estado.ENCERRADO);
      assertThat(e.aceitaReservas()).isFalse();
    }

    private Evento rascunho() {
      return new Evento(UUID.randomUUID(), ORG, "Show", AGORA.plusSeconds(86400), null);
    }
  }

  @Nested
  class LoteTest {

    @Test
    void loteAtivoDentroDaJanelaComSaldo() {
      Lote l = lote(10, 0, 0, false);
      assertThat(l.ativoEm(AGORA)).isTrue();
      assertThat(l.ativoEm(AGORA.minusSeconds(7200))).isFalse();
      assertThat(l.ativoEm(AGORA.plusSeconds(7200))).isFalse();
      assertThat(lote(10, 0, 0, true).ativoEm(AGORA)).isFalse();
      assertThat(lote(10, 4, 6, false).ativoEm(AGORA)).isFalse();
    }

    @Test
    void saldoEComporta() {
      Lote l = lote(10, 3, 5, false);
      assertThat(l.restantes()).isEqualTo(2);
      assertThat(l.comporta(2)).isTrue();
      assertThat(l.comporta(3)).isFalse();
    }

    @Test
    void validacoesDoLote() {
      Instant de = AGORA.minusSeconds(3600);
      Instant ate = AGORA.plusSeconds(3600);
      UUID s = UUID.randomUUID();
      assertThatThrownBy(() -> new Lote(null, s, "", 1, 1, 0, 0, de, ate, false))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Lote(null, s, "L", 0, 1, 0, 0, de, ate, false))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Lote(null, s, "L", 1, 0, 0, 0, de, ate, false))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Lote(null, s, "L", 1, 1, 0, 0, ate, de, false))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Lote(null, s, "L", 1, 1, 0, 0, null, de, false))
          .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void janelaNaoPodeTerminarDepoisDoEvento() {
      UUID s = UUID.randomUUID();
      Instant inicioEvento = AGORA.plusSeconds(3600);
      assertThatThrownBy(
              () ->
                  Lote.novo(
                      UUID.randomUUID(),
                      s,
                      "1º lote",
                      15000,
                      500,
                      AGORA,
                      inicioEvento.plusSeconds(1),
                      inicioEvento))
          .isInstanceOf(RegraVioladaException.class);
      Lote ok =
          Lote.novo(UUID.randomUUID(), s, "1º lote", 15000, 500, AGORA, inicioEvento, inicioEvento);
      assertThat(ok.reservados()).isZero();
      assertThat(ok.vendidos()).isZero();
      assertThat(ok.encerrado()).isFalse();
    }

    private Lote lote(int qtd, int reservados, int vendidos, boolean encerrado) {
      return new Lote(
          UUID.randomUUID(),
          UUID.randomUUID(),
          "Lote",
          1000,
          qtd,
          reservados,
          vendidos,
          AGORA.minusSeconds(3600),
          AGORA.plusSeconds(3600),
          encerrado);
    }
  }

  @Nested
  class SetorTest {

    @Test
    void setorNumeradoGera600Assentos() {
      Setor s =
          new Setor(
              UUID.randomUUID(), UUID.randomUUID(), "Cadeira", Setor.Tipo.NUMERADO, 20, 30, 0);
      assertThat(s.capacidade()).isEqualTo(600);
      List<Setor.Lugar> lugares = s.gerarLugares(UUID::randomUUID);
      assertThat(lugares).hasSize(600);
      assertThat(lugares.get(0).rotulo()).isEqualTo("A-1");
      assertThat(lugares.get(599).rotulo()).isEqualTo("T-30");
      assertThat(lugares.stream().map(Setor.Lugar::id).distinct()).hasSize(600);
    }

    @Test
    void setorPistaUsaCapacidade() {
      Setor s =
          new Setor(UUID.randomUUID(), UUID.randomUUID(), "Pista", Setor.Tipo.PISTA, 5, 5, 2000);
      assertThat(s.fileiras()).isZero();
      assertThat(s.assentosPorFileira()).isZero();
      List<Setor.Lugar> lugares = s.gerarLugares(UUID::randomUUID);
      assertThat(lugares).hasSize(2000);
      assertThat(lugares.get(1999).rotulo()).isEqualTo("P-2000");
    }

    @Test
    void validacoesDoSetor() {
      UUID e = UUID.randomUUID();
      assertThatThrownBy(() -> new Setor(null, e, "", Setor.Tipo.PISTA, 0, 0, 1))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Setor(null, e, "S", null, 0, 0, 1))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Setor(null, e, "S", Setor.Tipo.NUMERADO, 27, 1, 0))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Setor(null, e, "S", Setor.Tipo.NUMERADO, 0, 1, 0))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Setor(null, e, "S", Setor.Tipo.NUMERADO, 1, 0, 0))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new Setor(null, e, "S", Setor.Tipo.PISTA, 0, 0, 0))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(
              () -> new Setor(null, e, "S", Setor.Tipo.PISTA, 0, 0, Setor.CAPACIDADE_MAXIMA + 1))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Nested
  class PoliticaReservaTest {

    @Test
    void duracaoEhDezMinutos() {
      assertThat(PoliticaReserva.DURACAO).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void selecaoValidaVoltaOrdenada() {
      List<UUID> ids = new ArrayList<>();
      for (int i = 0; i < 6; i++) {
        ids.add(UUID.randomUUID());
      }
      List<UUID> ordenados = PoliticaReserva.validarSelecao(ids);
      assertThat(ordenados).isSorted().containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void selecaoInvalida() {
      UUID a = UUID.randomUUID();
      assertThatThrownBy(() -> PoliticaReserva.validarSelecao(List.of()))
          .extracting(x -> ((RegraVioladaException) x).codigo())
          .isEqualTo("SELECAO_VAZIA");
      assertThatThrownBy(() -> PoliticaReserva.validarSelecao(null))
          .isInstanceOf(RegraVioladaException.class);
      assertThatThrownBy(() -> PoliticaReserva.validarSelecao(List.of(a, a)))
          .extracting(x -> ((RegraVioladaException) x).codigo())
          .isEqualTo("ASSENTO_REPETIDO");
      List<UUID> sete = new ArrayList<>();
      for (int i = 0; i < 7; i++) {
        sete.add(UUID.randomUUID());
      }
      assertThatThrownBy(() -> PoliticaReserva.validarSelecao(sete))
          .extracting(x -> ((RegraVioladaException) x).codigo())
          .isEqualTo("LIMITE_ASSENTOS");
    }

    @Test
    void estadosFinaisDaReserva() {
      assertThat(EstadoReserva.ATIVA.finalizada()).isFalse();
      assertThat(EstadoReserva.CONFIRMADA.finalizada()).isTrue();
      assertThat(EstadoReserva.EXPIRADA.finalizada()).isTrue();
      assertThat(EstadoReserva.LIBERADA.finalizada()).isTrue();
    }
  }
}
