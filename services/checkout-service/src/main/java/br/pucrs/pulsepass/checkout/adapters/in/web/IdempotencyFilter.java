package br.pucrs.pulsepass.checkout.adapters.in.web;

import br.pucrs.pulsepass.checkout.application.port.Portas.IdempotenciaRepositorio;
import br.pucrs.pulsepass.checkout.application.port.Portas.RespostaGuardada;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.Decisao;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.Registro;
import br.pucrs.pulsepass.commons.security.UsuarioAtual;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Suporte nativo a {@code Idempotency-Key} (RNF05, US22). Executa depois da autenticação (o escopo
 * da chave é {@code (usuário, método + rota, chave)}) e antes do controller:
 *
 * <ul>
 *   <li>POST de escrita sem a chave → 400;
 *   <li>chave nova → processa e guarda status e corpo;
 *   <li>mesma chave e corpo, concluída → devolve a resposta guardada, sem novo efeito;
 *   <li>mesma chave e corpo, em andamento → 409 + {@code Retry-After: 1};
 *   <li>mesma chave com corpo diferente → 422.
 * </ul>
 */
@Component
public class IdempotencyFilter extends OncePerRequestFilter {

  static final String CABECALHO = "Idempotency-Key";
  private static final Pattern ROTAS =
      Pattern.compile("^/pedidos(/[0-9a-fA-F-]{36}/(pagamento|cancelamento))?/?$");

  private final IdempotenciaRepositorio repo;
  private final Clock clock;

  public IdempotencyFilter(IdempotenciaRepositorio repo, Clock clock) {
    this.repo = repo;
    this.clock = clock;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest req) {
    return !"POST".equals(req.getMethod()) || !ROTAS.matcher(req.getRequestURI()).matches();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
      throws ServletException, IOException {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (!(auth instanceof JwtAuthenticationToken)) {
      chain.doFilter(req, resp); // a segurança responde 401
      return;
    }
    String chave = req.getHeader(CABECALHO);
    if (chave == null || chave.isBlank()) {
      erro(resp, 400, "IDEMPOTENCY_KEY_AUSENTE", "Cabeçalho Idempotency-Key é obrigatório");
      return;
    }
    if (!PoliticaIdempotencia.chaveValida(chave)) {
      erro(resp, 400, "IDEMPOTENCY_KEY_INVALIDA", "Idempotency-Key inválida");
      return;
    }
    UUID usuario = UsuarioAtual.de(auth).id();
    byte[] corpo = req.getInputStream().readAllBytes();
    String escopo = req.getMethod() + " " + req.getRequestURI();
    String hash = sha256(escopo, corpo);
    Instant agora = Instant.now(clock);

    if (!repo.reservarChave(
        usuario, escopo, chave, hash, agora.plus(PoliticaIdempotencia.RETENCAO))) {
      Optional<Registro> existente = repo.buscar(usuario, escopo, chave);
      Decisao d = PoliticaIdempotencia.decidir(existente.orElse(null), hash, agora);
      switch (d) {
        case REPETIR_RESPOSTA -> {
          RespostaGuardada r = repo.resposta(usuario, escopo, chave).orElseThrow();
          resp.setStatus(r.status());
          resp.setHeader("Idempotent-Replayed", "true");
          resp.setContentType("application/json");
          resp.getWriter().write(r.corpo() == null ? "" : r.corpo());
          return;
        }
        case EM_PROCESSAMENTO -> {
          resp.setHeader("Retry-After", "1");
          erro(resp, 409, "EM_PROCESSAMENTO", "Requisição com esta chave ainda em processamento");
          return;
        }
        case CORPO_DIFERENTE -> {
          erro(
              resp,
              422,
              "CHAVE_REUTILIZADA_COM_OUTRO_CORPO",
              "Idempotency-Key já usada com outro corpo");
          return;
        }
        case PROCESSAR, RETOMAR -> {
          // Registro vencido ou abandonado: os casos de uso retomam a partir do estado da FSM.
          repo.remover(usuario, escopo, chave);
          if (!repo.reservarChave(
              usuario, escopo, chave, hash, agora.plus(PoliticaIdempotencia.RETENCAO))) {
            resp.setHeader("Retry-After", "1");
            erro(resp, 409, "EM_PROCESSAMENTO", "Requisição com esta chave em processamento");
            return;
          }
        }
        default -> throw new IllegalStateException("Decisão desconhecida " + d);
      }
    }

    ContentCachingResponseWrapper resposta = new ContentCachingResponseWrapper(resp);
    try {
      chain.doFilter(new CorpoRelido(req, corpo), resposta);
    } catch (IOException | ServletException | RuntimeException e) {
      repo.remover(usuario, escopo, chave);
      throw e;
    }
    int status = resposta.getStatus();
    if (PoliticaIdempotencia.guardarResposta(status)) {
      repo.concluir(
          usuario,
          escopo,
          chave,
          status,
          new String(resposta.getContentAsByteArray(), StandardCharsets.UTF_8));
    } else {
      repo.remover(usuario, escopo, chave); // 5xx: o cliente pode tentar de novo
    }
    resposta.copyBodyToResponse();
  }

  static String sha256(String escopo, byte[] corpo) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      md.update(escopo.getBytes(StandardCharsets.UTF_8));
      md.update((byte) 0);
      md.update(corpo);
      return HexFormat.of().formatHex(md.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void erro(HttpServletResponse resp, int status, String codigo, String msg)
      throws IOException {
    resp.setStatus(status);
    resp.setContentType("application/problem+json");
    resp.setCharacterEncoding("UTF-8");
    resp.getWriter()
        .write(
            "{\"status\":" + status + ",\"codigo\":\"" + codigo + "\",\"detail\":\"" + msg + "\"}");
  }

  /** Permite que o controller leia o corpo já consumido pelo filtro. */
  static final class CorpoRelido extends HttpServletRequestWrapper {
    private final byte[] corpo;

    CorpoRelido(HttpServletRequest req, byte[] corpo) {
      super(req);
      this.corpo = corpo;
    }

    @Override
    public ServletInputStream getInputStream() {
      ByteArrayInputStream in = new ByteArrayInputStream(corpo);
      return new ServletInputStream() {
        @Override
        public boolean isFinished() {
          return in.available() == 0;
        }

        @Override
        public boolean isReady() {
          return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
          throw new UnsupportedOperationException();
        }

        @Override
        public int read() {
          return in.read();
        }
      };
    }

    @Override
    public BufferedReader getReader() {
      return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }
  }
}
