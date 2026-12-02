package br.pucrs.pulsepass.iam.domain;

import java.util.Locale;
import java.util.Optional;

/** Os quatro perfis do enunciado (RBAC). O nome no Keycloak é o mesmo em minúsculas. */
public enum Papel {
  CLIENTE,
  ORGANIZADOR,
  OPERADOR,
  ADMIN;

  public String nomeKeycloak() {
    return name().toLowerCase(Locale.ROOT);
  }

  /**
   * Converte um nome de papel do Keycloak; papéis técnicos (ex.: servico_interno) são ignorados.
   */
  public static Optional<Papel> deKeycloak(String nome) {
    if (nome == null) {
      return Optional.empty();
    }
    for (Papel p : values()) {
      if (p.nomeKeycloak().equals(nome.toLowerCase(Locale.ROOT))) {
        return Optional.of(p);
      }
    }
    return Optional.empty();
  }
}
