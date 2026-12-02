package br.pucrs.pulsepass.inventory.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Setor do mapa (US11). Setor {@code NUMERADO} tem fileiras × assentos; setor {@code PISTA} tem
 * capacidade sem numeração, representada por vagas ({@code P-1..P-n}) com as mesmas garantias de
 * atomicidade dos assentos numerados.
 *
 * @param id identificador
 * @param eventoId evento
 * @param nome nome do setor
 * @param tipo numerado ou pista
 * @param fileiras fileiras (numerado)
 * @param assentosPorFileira assentos por fileira (numerado)
 * @param capacidade total de lugares
 */
public record Setor(
    UUID id,
    UUID eventoId,
    String nome,
    Tipo tipo,
    int fileiras,
    int assentosPorFileira,
    int capacidade) {

  /** Tipos de setor. */
  public enum Tipo {
    NUMERADO,
    PISTA
  }

  /** Limite de lugares por setor (protege o banco de mapas gigantes acidentais). */
  public static final int CAPACIDADE_MAXIMA = 20_000;

  /** Até 26 fileiras (A–Z) em setores numerados. */
  public static final int FILEIRAS_MAXIMAS = 26;

  public Setor {
    if (nome == null || nome.isBlank()) {
      throw new IllegalArgumentException("nome do setor é obrigatório");
    }
    if (tipo == null) {
      throw new IllegalArgumentException("tipo do setor é obrigatório");
    }
    if (tipo == Tipo.NUMERADO) {
      if (fileiras < 1 || fileiras > FILEIRAS_MAXIMAS || assentosPorFileira < 1) {
        throw new IllegalArgumentException("setor numerado exige 1 a 26 fileiras e assentos > 0");
      }
      capacidade = fileiras * assentosPorFileira;
    } else {
      fileiras = 0;
      assentosPorFileira = 0;
    }
    if (capacidade < 1 || capacidade > CAPACIDADE_MAXIMA) {
      throw new IllegalArgumentException("capacidade deve estar entre 1 e " + CAPACIDADE_MAXIMA);
    }
  }

  /** Lugar gerado para o mapa. */
  public record Lugar(UUID id, String rotulo, int fileira, int numero) {}

  /** Gera os lugares do setor (20 × 30 = 600 assentos "A-1" a "T-30"; pista "P-1" a "P-n"). */
  public List<Lugar> gerarLugares(Supplier<UUID> ids) {
    List<Lugar> lugares = new ArrayList<>(capacidade);
    if (tipo == Tipo.NUMERADO) {
      for (int f = 0; f < fileiras; f++) {
        char letra = (char) ('A' + f);
        for (int n = 1; n <= assentosPorFileira; n++) {
          lugares.add(new Lugar(ids.get(), letra + "-" + n, f + 1, n));
        }
      }
    } else {
      for (int n = 1; n <= capacidade; n++) {
        lugares.add(new Lugar(ids.get(), "P-" + n, 0, n));
      }
    }
    return lugares;
  }
}
