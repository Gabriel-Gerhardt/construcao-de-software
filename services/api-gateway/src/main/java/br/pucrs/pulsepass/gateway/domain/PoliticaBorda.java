package br.pucrs.pulsepass.gateway.domain;

import java.time.Instant;

/**
 * Regras da borda sem framework: revogação de tokens (ADR-004, item 5; RNF19) e chave do limite de
 * taxa (RNF04).
 */
public final class PoliticaBorda {

  private PoliticaBorda() {}

  /**
   * Token revogado?
   *
   * @param sidRevogado a sessão do token está na lista {@code iam:revogado:{sid}}
   * @param emitidoEm {@code iat} do token
   * @param usuarioRevogadoDesde valor de {@code iam:revogado-usuario:{sub}} (segundos), ou null
   */
  public static boolean revogado(
      boolean sidRevogado, Instant emitidoEm, Long usuarioRevogadoDesde) {
    if (sidRevogado) {
      return true;
    }
    if (usuarioRevogadoDesde == null) {
      return false;
    }
    // Tokens emitidos antes da revogação deixam de valer; os renovados depois continuam.
    return emitidoEm == null || emitidoEm.getEpochSecond() < usuarioRevogadoDesde;
  }

  /**
   * Chave do limite de taxa: o usuário autenticado; sem login, o IP do cliente (primeiro valor do
   * {@code X-Forwarded-For}, que o Nginx da SPA preenche).
   */
  public static String chaveLimite(String sub, String xForwardedFor, String ipRemoto) {
    if (sub != null && !sub.isBlank()) {
      return "u:" + sub;
    }
    if (xForwardedFor != null && !xForwardedFor.isBlank()) {
      return "ip:" + xForwardedFor.split(",")[0].trim();
    }
    return "ip:" + (ipRemoto == null ? "desconhecido" : ipRemoto);
  }
}
