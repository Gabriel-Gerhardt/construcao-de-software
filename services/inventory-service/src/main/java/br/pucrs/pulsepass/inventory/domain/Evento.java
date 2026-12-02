package br.pucrs.pulsepass.inventory.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Evento (show, jogo, festival). Ciclo de vida RASCUNHO → PUBLICADO → ENCERRADO (documento 2, seção
 * 2.3.1). Domínio puro, sem dependência de framework (RNF34).
 */
public final class Evento {

  /** Estados do evento. */
  public enum Estado {
    RASCUNHO,
    PUBLICADO,
    ENCERRADO
  }

  private final UUID id;
  private final UUID organizadorId;
  private final String nome;
  private final Instant inicio;
  private Estado estado;

  public Evento(UUID id, UUID organizadorId, String nome, Instant inicio, Estado estado) {
    if (id == null || organizadorId == null) {
      throw new IllegalArgumentException("id e organizador são obrigatórios");
    }
    if (nome == null || nome.isBlank()) {
      throw new IllegalArgumentException("nome do evento é obrigatório");
    }
    if (inicio == null) {
      throw new IllegalArgumentException("data/hora de início é obrigatória");
    }
    this.id = id;
    this.organizadorId = organizadorId;
    this.nome = nome.strip();
    this.inicio = inicio;
    this.estado = estado == null ? Estado.RASCUNHO : estado;
  }

  /** Novo evento sempre nasce em Rascunho e no futuro (US09). */
  public static Evento novo(
      UUID id, UUID organizadorId, String nome, Instant inicio, Instant agora) {
    if (!inicio.isAfter(agora)) {
      throw new IllegalArgumentException("o evento deve começar no futuro");
    }
    return new Evento(id, organizadorId, nome, inicio, Estado.RASCUNHO);
  }

  public boolean pertenceA(UUID usuarioId) {
    return organizadorId.equals(usuarioId);
  }

  /** Mapa e lotes só podem ser alterados em Rascunho. */
  public void exigirEditavel() {
    if (estado != Estado.RASCUNHO) {
      throw new RegraVioladaException(
          "EVENTO_NAO_EDITAVEL", "Setores só podem ser alterados com o evento em Rascunho");
    }
  }

  /**
   * Publica o evento (US12): exige ao menos um setor (mapa) e um lote.
   *
   * @param setores quantidade de setores cadastrados
   * @param lotes quantidade de lotes cadastrados
   */
  public void publicar(int setores, int lotes) {
    if (estado != Estado.RASCUNHO) {
      throw new RegraVioladaException(
          "EVENTO_NAO_EDITAVEL", "Só eventos em Rascunho são publicados");
    }
    if (setores == 0) {
      throw new RegraVioladaException(
          "SEM_MAPA", "Cadastre ao menos um setor (mapa de assentos) antes de publicar");
    }
    if (lotes == 0) {
      throw new RegraVioladaException("SEM_LOTE", "Cadastre ao menos um lote antes de publicar");
    }
    estado = Estado.PUBLICADO;
  }

  public void encerrar() {
    if (estado != Estado.PUBLICADO) {
      throw new RegraVioladaException(
          "EVENTO_NAO_PUBLICADO", "Só eventos publicados são encerrados");
    }
    estado = Estado.ENCERRADO;
  }

  public boolean aceitaReservas() {
    return estado == Estado.PUBLICADO;
  }

  public UUID id() {
    return id;
  }

  public UUID organizadorId() {
    return organizadorId;
  }

  public String nome() {
    return nome;
  }

  public Instant inicio() {
    return inicio;
  }

  public Estado estado() {
    return estado;
  }
}
