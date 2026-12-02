package br.pucrs.pulsepass.inventory.domain;

import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Regras da reserva (US18, US19, RNF01–RNF03). */
public final class PoliticaReserva {

  /** Expiração estrita: 10 minutos [Enunciado]. */
  public static final Duration DURACAO = Duration.ofMinutes(10);

  /** Limite de assentos por pedido (US18). */
  public static final int MAXIMO_ASSENTOS = 6;

  private PoliticaReserva() {}

  /**
   * Valida a seleção e devolve os ids em ordem crescente — a ordem em que os bloqueios de linha são
   * obtidos no banco, para evitar <i>deadlock</i> entre reservas concorrentes.
   */
  public static List<UUID> validarSelecao(Collection<UUID> assentos) {
    if (assentos == null || assentos.isEmpty()) {
      throw new RegraVioladaException("SELECAO_VAZIA", "Selecione ao menos um assento");
    }
    Set<UUID> unicos = new HashSet<>(assentos);
    if (unicos.size() != assentos.size()) {
      throw new RegraVioladaException("ASSENTO_REPETIDO", "Assento repetido na seleção");
    }
    if (unicos.size() > MAXIMO_ASSENTOS) {
      throw new RegraVioladaException(
          "LIMITE_ASSENTOS", "Máximo de " + MAXIMO_ASSENTOS + " assentos por pedido");
    }
    return unicos.stream().sorted().toList();
  }

  /** Estados da reserva (documento 2, seção 2.5). */
  public enum EstadoReserva {
    ATIVA,
    CONFIRMADA,
    EXPIRADA,
    LIBERADA;

    public boolean finalizada() {
      return this != ATIVA;
    }
  }

  /** Estados do assento. VENDIDO nunca volta a DISPONIVEL (invariante I5). */
  public enum EstadoAssento {
    DISPONIVEL,
    RESERVADO,
    VENDIDO,
    BLOQUEADO
  }
}
