package br.pucrs.pulsepass.telemetry.domain;

import java.util.List;
import java.util.Set;

/** Regras do lote de navegação enviado pela SPA (US36). */
public final class LoteNavegacao {

  /** Tipos aceitos na ingestão pública. */
  public static final Set<String> TIPOS = Set.of("EventoVisualizado", "CheckoutIniciado");

  /** Tamanho máximo do lote. */
  public static final int MAXIMO = 50;

  private LoteNavegacao() {}

  /**
   * Valida o lote.
   *
   * @throws IllegalArgumentException se vazio, grande demais ou com tipo desconhecido
   */
  public static void validar(List<String> tipos) {
    if (tipos == null || tipos.isEmpty()) {
      throw new IllegalArgumentException("Lote vazio");
    }
    if (tipos.size() > MAXIMO) {
      throw new IllegalArgumentException("Lote acima de " + MAXIMO + " eventos");
    }
    for (String t : tipos) {
      if (!TIPOS.contains(t)) {
        throw new IllegalArgumentException("Tipo de navegação desconhecido: " + t);
      }
    }
  }
}
