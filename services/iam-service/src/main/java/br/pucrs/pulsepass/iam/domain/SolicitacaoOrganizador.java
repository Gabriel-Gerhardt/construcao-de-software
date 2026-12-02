package br.pucrs.pulsepass.iam.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Pedido de credenciamento de organizador (US05, US06). Estados: SOLICITADO → APROVADO | RECUSADO;
 * APROVADO → BLOQUEADO; BLOQUEADO → APROVADO (reativação). Só o Admin decide.
 */
public final class SolicitacaoOrganizador {

  /** Estados. */
  public enum Estado {
    SOLICITADO,
    APROVADO,
    RECUSADO,
    BLOQUEADO
  }

  /** Decisões do administrador. */
  public enum Decisao {
    APROVAR,
    RECUSAR,
    BLOQUEAR
  }

  private final UUID usuarioId;
  private String razaoSocial;
  private String documento;
  private Estado estado;
  private UUID decididoPor;
  private String motivo;
  private Instant atualizadoEm;

  public SolicitacaoOrganizador(
      UUID usuarioId,
      String razaoSocial,
      String documento,
      Estado estado,
      UUID decididoPor,
      String motivo,
      Instant atualizadoEm) {
    this.usuarioId = usuarioId;
    this.razaoSocial = razaoSocial;
    this.documento = documento;
    this.estado = estado;
    this.decididoPor = decididoPor;
    this.motivo = motivo;
    this.atualizadoEm = atualizadoEm;
  }

  /** Nova solicitação, validando os campos. */
  public static SolicitacaoOrganizador nova(
      UUID usuarioId, String razaoSocial, String documento, Instant agora) {
    if (razaoSocial == null || razaoSocial.isBlank() || razaoSocial.length() > 200) {
      throw new RegraIamException("RAZAO_SOCIAL_INVALIDA", "Informe a razão social (até 200)");
    }
    String doc = Documento.normalizarCnpjOuCpf(documento);
    return new SolicitacaoOrganizador(
        usuarioId, razaoSocial.trim(), doc, Estado.SOLICITADO, null, null, agora);
  }

  /** Reabre uma solicitação recusada (o usuário pode tentar de novo). */
  public void reenviar(String novaRazao, String novoDocumento, Instant agora) {
    if (estado != Estado.RECUSADO) {
      throw new RegraIamException(
          "SOLICITACAO_EXISTENTE", "Já existe solicitação no estado " + estado);
    }
    SolicitacaoOrganizador n = nova(usuarioId, novaRazao, novoDocumento, agora);
    this.estado = Estado.SOLICITADO;
    this.motivo = null;
    this.decididoPor = null;
    this.atualizadoEm = agora;
    this.razaoSocial = n.razaoSocial;
    this.documento = n.documento;
  }

  /**
   * Aplica a decisão do admin.
   *
   * @return o novo estado
   */
  public Estado decidir(Decisao d, UUID admin, String motivo, Instant agora) {
    if (admin == null) {
      throw new RegraIamException("ADMIN_OBRIGATORIO", "Decisão exige um administrador");
    }
    if (admin.equals(usuarioId)) {
      throw new RegraIamException("AUTO_APROVACAO", "Admin não decide a própria solicitação");
    }
    Estado novo =
        switch (d) {
          case APROVAR -> {
            if (estado != Estado.SOLICITADO && estado != Estado.BLOQUEADO) {
              throw transicao(d);
            }
            yield Estado.APROVADO;
          }
          case RECUSAR -> {
            if (estado != Estado.SOLICITADO) {
              throw transicao(d);
            }
            if (motivo == null || motivo.isBlank()) {
              throw new RegraIamException("MOTIVO_OBRIGATORIO", "Informe o motivo da recusa");
            }
            yield Estado.RECUSADO;
          }
          case BLOQUEAR -> {
            if (estado != Estado.APROVADO) {
              throw transicao(d);
            }
            if (motivo == null || motivo.isBlank()) {
              throw new RegraIamException("MOTIVO_OBRIGATORIO", "Informe o motivo do bloqueio");
            }
            yield Estado.BLOQUEADO;
          }
        };
    this.estado = novo;
    this.decididoPor = admin;
    this.motivo = motivo == null ? null : motivo.trim();
    this.atualizadoEm = agora;
    return novo;
  }

  private RegraIamException transicao(Decisao d) {
    return new RegraIamException(
        "TRANSICAO_INVALIDA",
        "Não é possível " + d.name().toLowerCase() + " uma solicitação " + estado);
  }

  /** O papel organizador deve existir no Keycloak neste estado. */
  public boolean concedePapel() {
    return estado == Estado.APROVADO;
  }

  public UUID usuarioId() {
    return usuarioId;
  }

  public String razaoSocial() {
    return razaoSocial;
  }

  public String documento() {
    return documento;
  }

  public Estado estado() {
    return estado;
  }

  public UUID decididoPor() {
    return decididoPor;
  }

  public String motivo() {
    return motivo;
  }

  public Instant atualizadoEm() {
    return atualizadoEm;
  }
}
