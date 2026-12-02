package br.pucrs.pulsepass.iam.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.iam.domain.PoliticaRefresh.Acao;
import br.pucrs.pulsepass.iam.domain.PoliticaRefresh.Situacao;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador.Decisao;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador.Estado;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Regras do IAM: organizadores (US05/US06), sessão (US03, US04, RNF19) e cifra (ADR-004). */
class IamDominioTest {

  static final Instant T0 = Instant.parse("2026-12-02T12:00:00Z");
  static final String CNPJ = "11.222.333/0001-81";
  final UUID usuario = UUID.randomUUID();
  final UUID admin = UUID.randomUUID();

  @Nested
  class Documentos {

    @ParameterizedTest
    @ValueSource(
        strings = {"11.222.333/0001-81", "11222333000181", "529.982.247-25", "52998224725"})
    void aceitaCpfECnpjValidos(String d) {
      assertThat(Documento.normalizarCnpjOuCpf(d)).matches("\\d{11}|\\d{14}");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "123",
          "11.222.333/0001-82",
          "529.982.247-26",
          "00000000000",
          "11111111111111",
          "abc"
        })
    void rejeitaInvalidos(String d) {
      assertThatThrownBy(() -> Documento.normalizarCnpjOuCpf(d))
          .isInstanceOf(RegraIamException.class)
          .hasMessageContaining("inválido");
    }

    @Test
    void rejeitaNulo() {
      assertThatThrownBy(() -> Documento.normalizarCnpjOuCpf(null))
          .isInstanceOf(RegraIamException.class);
    }
  }

  @Nested
  class Solicitacoes {

    SolicitacaoOrganizador nova() {
      return SolicitacaoOrganizador.nova(usuario, "  Eventos Sul Ltda ", CNPJ, T0);
    }

    @Test
    void novaComecaSolicitadaENormalizada() {
      SolicitacaoOrganizador s = nova();
      assertThat(s.estado()).isEqualTo(Estado.SOLICITADO);
      assertThat(s.razaoSocial()).isEqualTo("Eventos Sul Ltda");
      assertThat(s.documento()).isEqualTo("11222333000181");
      assertThat(s.concedePapel()).isFalse();
    }

    @Test
    void razaoSocialObrigatoria() {
      assertThatThrownBy(() -> SolicitacaoOrganizador.nova(usuario, " ", CNPJ, T0))
          .isInstanceOf(RegraIamException.class);
      assertThatThrownBy(() -> SolicitacaoOrganizador.nova(usuario, "x".repeat(201), CNPJ, T0))
          .isInstanceOf(RegraIamException.class);
    }

    @Test
    void aprovarDepoisBloquearDepoisReativar() {
      SolicitacaoOrganizador s = nova();
      assertThat(s.decidir(Decisao.APROVAR, admin, null, T0)).isEqualTo(Estado.APROVADO);
      assertThat(s.concedePapel()).isTrue();
      assertThat(s.decididoPor()).isEqualTo(admin);
      assertThat(s.decidir(Decisao.BLOQUEAR, admin, "fraude", T0)).isEqualTo(Estado.BLOQUEADO);
      assertThat(s.motivo()).isEqualTo("fraude");
      assertThat(s.decidir(Decisao.APROVAR, admin, null, T0)).isEqualTo(Estado.APROVADO);
    }

    @Test
    void recusaExigeMotivoEPermiteReenvio() {
      SolicitacaoOrganizador s = nova();
      assertThatThrownBy(() -> s.decidir(Decisao.RECUSAR, admin, " ", T0))
          .hasFieldOrPropertyWithValue("codigo", "MOTIVO_OBRIGATORIO");
      s.decidir(Decisao.RECUSAR, admin, "documento ilegível", T0);
      assertThat(s.estado()).isEqualTo(Estado.RECUSADO);
      s.reenviar("Outra Razão", "529.982.247-25", T0.plusSeconds(60));
      assertThat(s.estado()).isEqualTo(Estado.SOLICITADO);
      assertThat(s.razaoSocial()).isEqualTo("Outra Razão");
      assertThat(s.documento()).isEqualTo("52998224725");
      assertThat(s.motivo()).isNull();
      assertThat(s.atualizadoEm()).isEqualTo(T0.plusSeconds(60));
    }

    @Test
    void naoReenviaSeNaoFoiRecusada() {
      SolicitacaoOrganizador s = nova();
      assertThatThrownBy(() -> s.reenviar("X", CNPJ, T0))
          .hasFieldOrPropertyWithValue("codigo", "SOLICITACAO_EXISTENTE");
    }

    @ParameterizedTest
    @CsvSource({
      "BLOQUEAR,SOLICITADO",
      "RECUSAR,APROVADO",
      "APROVAR,APROVADO",
      "APROVAR,RECUSADO",
      "BLOQUEAR,RECUSADO"
    })
    void transicoesInvalidas(Decisao d, Estado origem) {
      SolicitacaoOrganizador s =
          new SolicitacaoOrganizador(usuario, "R", "11222333000181", origem, null, null, T0);
      assertThatThrownBy(() -> s.decidir(d, admin, "motivo", T0))
          .hasFieldOrPropertyWithValue("codigo", "TRANSICAO_INVALIDA");
    }

    @Test
    void bloqueioExigeMotivo() {
      SolicitacaoOrganizador s = nova();
      s.decidir(Decisao.APROVAR, admin, null, T0);
      assertThatThrownBy(() -> s.decidir(Decisao.BLOQUEAR, admin, null, T0))
          .hasFieldOrPropertyWithValue("codigo", "MOTIVO_OBRIGATORIO");
    }

    @Test
    void adminNaoDecideAPropriaNemSemIdentidade() {
      SolicitacaoOrganizador s = nova();
      assertThatThrownBy(() -> s.decidir(Decisao.APROVAR, usuario, null, T0))
          .hasFieldOrPropertyWithValue("codigo", "AUTO_APROVACAO");
      assertThatThrownBy(() -> s.decidir(Decisao.APROVAR, null, null, T0))
          .hasFieldOrPropertyWithValue("codigo", "ADMIN_OBRIGATORIO");
    }
  }

  @Nested
  class Sessao {

    @Test
    void ativaRenovaDesconhecidaRecusa() {
      assertThat(PoliticaRefresh.decidir(Situacao.ATIVA, null)).isEqualTo(Acao.RENOVAR);
      assertThat(PoliticaRefresh.decidir(Situacao.DESCONHECIDA, null)).isEqualTo(Acao.RECUSAR);
    }

    @Test
    void reusoAposToleranciaRevogaFamilia() {
      assertThat(PoliticaRefresh.decidir(Situacao.JA_USADA, Duration.ofSeconds(3)))
          .isEqualTo(Acao.RECUSAR_SEM_REVOGAR);
      assertThat(PoliticaRefresh.decidir(Situacao.JA_USADA, Duration.ofSeconds(10)))
          .isEqualTo(Acao.RECUSAR_SEM_REVOGAR);
      assertThat(PoliticaRefresh.decidir(Situacao.JA_USADA, Duration.ofSeconds(11)))
          .isEqualTo(Acao.REVOGAR_FAMILIA);
      assertThat(PoliticaRefresh.decidir(Situacao.JA_USADA, null)).isEqualTo(Acao.REVOGAR_FAMILIA);
      assertThat(PoliticaRefresh.decidir(Situacao.JA_USADA, Duration.ofSeconds(-1)))
          .isEqualTo(Acao.REVOGAR_FAMILIA);
    }

    @ParameterizedTest
    @CsvSource(
        value = {
          "/eventos/1,/eventos/1",
          "https://mal.example,/",
          "//mal.example,/",
          "NULL,/",
          "'',/",
          "/a\\b,/",
          "eventos,/"
        },
        nullValues = "NULL")
    void destinoSoRelativo(String entrada, String esperado) {
      assertThat(PoliticaRefresh.destinoSeguro(entrada)).isEqualTo(esperado);
    }

    @Test
    void destinoComQuebraDeLinhaRejeitado() {
      assertThat(PoliticaRefresh.destinoSeguro("/a\r\nSet-Cookie: x")).isEqualTo("/");
    }
  }

  @Nested
  class Cifra {

    final CifraSessao cifra = new CifraSessao(new byte[32]);

    @Test
    void idaEVolta() {
      String c = cifra.cifrar("refresh-token-xyz", "sessao-1");
      assertThat(c).doesNotContain("refresh-token-xyz");
      assertThat(cifra.decifrar(c, "sessao-1")).isEqualTo("refresh-token-xyz");
    }

    @Test
    void ivAleatorioGeraCifrasDiferentes() {
      assertThat(cifra.cifrar("a", "s")).isNotEqualTo(cifra.cifrar("a", "s"));
    }

    @Test
    void outraSessaoOuAdulteracaoFalham() {
      String c = cifra.cifrar("token", "sessao-1");
      assertThatThrownBy(() -> cifra.decifrar(c, "sessao-2"))
          .isInstanceOf(IllegalArgumentException.class);
      byte[] b = java.util.Base64.getDecoder().decode(c);
      b[b.length - 1] ^= 1;
      String adulterado = java.util.Base64.getEncoder().encodeToString(b);
      assertThatThrownBy(() -> cifra.decifrar(adulterado, "sessao-1"))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> cifra.decifrar("AAAA", "sessao-1"))
          .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void outraChaveFalha() {
      byte[] k = new byte[32];
      k[0] = 1;
      String c = new CifraSessao(k).cifrar("token", "s");
      assertThatThrownBy(() -> cifra.decifrar(c, "s")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void chaveDeTamanhoErrado() {
      assertThatThrownBy(() -> new CifraSessao(new byte[16]))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> new CifraSessao(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void identificadorTem256Bits() {
      String id = CifraSessao.novoIdentificador(new SecureRandom());
      assertThat(id).hasSize(43).matches("[A-Za-z0-9_-]+");
    }
  }

  @Test
  void papeisDoKeycloak() {
    assertThat(Papel.deKeycloak("organizador")).contains(Papel.ORGANIZADOR);
    assertThat(Papel.deKeycloak("ADMIN")).contains(Papel.ADMIN);
    assertThat(Papel.deKeycloak("servico_interno")).isEmpty();
    assertThat(Papel.deKeycloak(null)).isEmpty();
    assertThat(Papel.OPERADOR.nomeKeycloak()).isEqualTo("operador");
  }
}
