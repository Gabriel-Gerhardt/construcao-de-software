package br.pucrs.pulsepass.iam.adapters.in.web;

import br.pucrs.pulsepass.iam.application.AutenticacaoBff;
import br.pucrs.pulsepass.iam.application.AutenticacaoBff.SessaoAtiva;
import br.pucrs.pulsepass.iam.application.AutenticacaoBff.SessaoInvalidaException;
import br.pucrs.pulsepass.iam.domain.PoliticaRefresh;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints públicos do BFF (documento 1, seção 1.3.3). O refresh token do Keycloak nunca sai do
 * servidor: a SPA só tem o cookie {@code HttpOnly} com o identificador opaco e o access token em
 * memória.
 */
@RestController
public class AuthController {

  static final String COOKIE = "PP_SESSAO";

  /** Cabeçalho exigido em POST: força pré-voo CORS e barra CSRF por formulário. */
  static final String CABECALHO_CSRF = "X-Requested-With";

  private final AutenticacaoBff bff;
  private final boolean cookieSeguro;

  public AuthController(
      AutenticacaoBff bff, @Value("${pulsepass.iam.cookie-seguro:true}") boolean cookieSeguro) {
    this.bff = bff;
    this.cookieSeguro = cookieSeguro;
  }

  /** Resposta do refresh (sem refresh token). */
  public record TokenResponse(
      String accessToken, java.time.Instant expiraEm, AutenticacaoBff.UsuarioView usuario) {}

  @GetMapping("/auth/login")
  ResponseEntity<Void> login(@RequestParam(required = false) String destino) {
    return ResponseEntity.status(HttpStatus.FOUND)
        .location(URI.create(bff.iniciarLogin(destino)))
        .build();
  }

  @GetMapping("/auth/callback")
  ResponseEntity<Void> callback(
      @RequestParam(required = false) String code,
      @RequestParam(required = false) String state,
      @RequestParam(required = false) String error,
      HttpServletRequest req) {
    try {
      AutenticacaoBff.Callback c = bff.concluirLogin(code, state, error, ip(req));
      return ResponseEntity.status(HttpStatus.FOUND)
          .header(HttpHeaders.SET_COOKIE, cookie(c.sessaoId(), PoliticaRefresh.DURACAO_SESSAO))
          .location(URI.create(c.destino()))
          .build();
    } catch (SessaoInvalidaException e) {
      return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/?erroLogin=1")).build();
    }
  }

  @PostMapping("/auth/refresh")
  ResponseEntity<?> refresh(
      @CookieValue(name = COOKIE, required = false) String sessao,
      @RequestHeader(name = CABECALHO_CSRF, required = false) String csrf,
      HttpServletRequest req) {
    if (csrf == null) {
      return semCabecalho();
    }
    try {
      SessaoAtiva s = bff.renovar(sessao, ip(req));
      return ResponseEntity.ok()
          .header(HttpHeaders.SET_COOKIE, cookie(s.sessaoId(), PoliticaRefresh.DURACAO_SESSAO))
          .header(HttpHeaders.CACHE_CONTROL, "no-store")
          .body(new TokenResponse(s.accessToken(), s.expiraEm(), s.usuario()));
    } catch (SessaoInvalidaException e) {
      ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
      p.setProperty("codigo", "SESSAO_INVALIDA");
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
          .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
          .body(p);
    }
  }

  @PostMapping("/auth/logout")
  ResponseEntity<?> logout(
      @CookieValue(name = COOKIE, required = false) String sessao,
      @RequestHeader(name = CABECALHO_CSRF, required = false) String csrf,
      HttpServletRequest req) {
    if (csrf == null) {
      return semCabecalho();
    }
    bff.sair(sessao, ip(req));
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
        .build();
  }

  private String cookie(String valor, Duration vida) {
    return ResponseCookie.from(COOKIE, valor)
        .httpOnly(true)
        .secure(cookieSeguro)
        .sameSite("Strict")
        .path("/auth")
        .maxAge(vida)
        .build()
        .toString();
  }

  private static ResponseEntity<ProblemDetail> semCabecalho() {
    ProblemDetail p =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.FORBIDDEN, "Cabeçalho " + CABECALHO_CSRF + " obrigatório");
    p.setProperty("codigo", "CSRF");
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(p);
  }

  static String ip(HttpServletRequest req) {
    String xff = req.getHeader("X-Forwarded-For");
    if (xff != null && !xff.isBlank()) {
      return xff.split(",")[0].trim();
    }
    return req.getRemoteAddr();
  }
}
