package br.pucrs.pulsepass.commons.security;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Dados do usuário autenticado extraídos do JWT.
 *
 * @param id {@code sub} do Keycloak
 * @param nome nome de exibição
 * @param email e-mail
 * @param papeis papéis RBAC sem o prefixo {@code ROLE_}
 */
public record UsuarioAtual(UUID id, String nome, String email, Set<String> papeis) {

  public boolean tem(String papel) {
    return papeis.contains(papel);
  }

  public static UsuarioAtual de(Authentication auth) {
    if (!(auth instanceof JwtAuthenticationToken token)) {
      throw new IllegalStateException("Requisição sem JWT");
    }
    Jwt jwt = token.getToken();
    String nome = jwt.getClaimAsString("name");
    if (nome == null || nome.isBlank()) {
      nome = jwt.getClaimAsString("preferred_username");
    }
    Set<String> papeis =
        token.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .filter(a -> a.startsWith("ROLE_"))
            .map(a -> a.substring(5))
            .collect(Collectors.toUnmodifiableSet());
    return new UsuarioAtual(
        UUID.fromString(jwt.getSubject()), nome, jwt.getClaimAsString("email"), papeis);
  }

  public static UsuarioAtual atual() {
    return de(SecurityContextHolder.getContext().getAuthentication());
  }
}
