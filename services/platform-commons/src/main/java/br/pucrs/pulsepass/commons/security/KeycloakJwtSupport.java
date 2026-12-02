package br.pucrs.pulsepass.commons.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Utilitários de validação de tokens do Keycloak (RNF18).
 *
 * <p>O navegador fala com o Keycloak pelo endereço público (ex.: {@code http://localhost:8180}),
 * enquanto os serviços buscam o JWKS pela rede interna ({@code http://keycloak:8080}). Por isso o
 * decodificador usa o {@code jwk-set-uri} interno e valida o {@code iss} esperado (público)
 * separadamente.
 */
public final class KeycloakJwtSupport {

  private KeycloakJwtSupport() {}

  public static NimbusJwtDecoder decoder(String jwkSetUri, String issuerEsperado) {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
    OAuth2TokenValidator<Jwt> validador =
        issuerEsperado == null || issuerEsperado.isBlank()
            ? JwtValidators.createDefault()
            : new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuerEsperado));
    decoder.setJwtValidator(validador);
    return decoder;
  }

  /** Extrai os papéis do realm ({@code realm_access.roles}) como {@code ROLE_<PAPEL>}. */
  public static Collection<GrantedAuthority> papeis(Jwt jwt) {
    List<GrantedAuthority> lista = new ArrayList<>();
    Object realmAccess = jwt.getClaims().get("realm_access");
    if (realmAccess instanceof Map<?, ?> mapa && mapa.get("roles") instanceof Collection<?> roles) {
      for (Object r : roles) {
        lista.add(new SimpleGrantedAuthority("ROLE_" + r.toString().toUpperCase(Locale.ROOT)));
      }
    }
    return lista;
  }

  /** Conversor usado em {@code oauth2ResourceServer().jwt().jwtAuthenticationConverter(...)}. */
  public static Converter<Jwt, AbstractAuthenticationToken> conversor() {
    return jwt -> new JwtAuthenticationToken(jwt, papeis(jwt), jwt.getSubject());
  }
}
