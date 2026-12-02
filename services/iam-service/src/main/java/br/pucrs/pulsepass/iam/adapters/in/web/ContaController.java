package br.pucrs.pulsepass.iam.adapters.in.web;

import br.pucrs.pulsepass.commons.security.UsuarioAtual;
import br.pucrs.pulsepass.iam.application.GestaoContas;
import br.pucrs.pulsepass.iam.application.port.Portas.Auditoria;
import br.pucrs.pulsepass.iam.application.port.Portas.IamRepositorio;
import br.pucrs.pulsepass.iam.application.port.Portas.UsuarioResumo;
import br.pucrs.pulsepass.iam.domain.Papel;
import br.pucrs.pulsepass.iam.domain.RegraIamException;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador.Decisao;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador.Estado;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organizadores (US05, US06), papéis (US07), auditoria (US08) e lista de operadores (vínculo a
 * eventos).
 */
@RestController
public class ContaController {

  private final GestaoContas contas;
  private final IamRepositorio repo;

  public ContaController(GestaoContas contas, IamRepositorio repo) {
    this.contas = contas;
    this.repo = repo;
  }

  /** Corpo da solicitação. */
  public record SolicitacaoRequest(@NotBlank String razaoSocial, @NotBlank String documento) {}

  /** Corpo da decisão. */
  public record DecisaoRequest(@NotNull Decisao decisao, String motivo) {}

  /** Corpo da troca de papéis. */
  public record PapeisRequest(@NotNull Set<Papel> papeis) {}

  /** Solicitação na resposta. */
  public record SolicitacaoView(
      UUID usuarioId,
      String nome,
      String email,
      String razaoSocial,
      String documento,
      Estado estado,
      String motivo,
      Instant atualizadoEm) {}

  @PostMapping("/organizadores/solicitacoes")
  @PreAuthorize("isAuthenticated()")
  ResponseEntity<SolicitacaoView> solicitar(
      @Valid @RequestBody SolicitacaoRequest r, HttpServletRequest req) {
    UsuarioAtual u = UsuarioAtual.atual();
    repo.upsertUsuario(u.id(), u.nome(), u.email(), papeis(u));
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(
            view(contas.solicitar(u.id(), r.razaoSocial(), r.documento(), AuthController.ip(req))));
  }

  @GetMapping("/organizadores/solicitacoes/minha")
  @PreAuthorize("isAuthenticated()")
  ResponseEntity<SolicitacaoView> minha() {
    return contas
        .minhaSolicitacao(UsuarioAtual.atual().id())
        .map(this::view)
        .map(ResponseEntity::ok)
        .orElse(ResponseEntity.noContent().build());
  }

  @GetMapping("/admin/organizadores")
  @PreAuthorize("hasRole('ADMIN')")
  List<SolicitacaoView> solicitacoes(@RequestParam(required = false) Estado estado) {
    return contas.solicitacoes(estado).stream().map(this::view).toList();
  }

  @PatchMapping("/admin/organizadores/{usuarioId}")
  @PreAuthorize("hasRole('ADMIN')")
  SolicitacaoView decidir(
      @PathVariable UUID usuarioId, @Valid @RequestBody DecisaoRequest r, HttpServletRequest req) {
    return view(
        contas.decidir(
            UsuarioAtual.atual().id(), usuarioId, r.decisao(), r.motivo(), AuthController.ip(req)));
  }

  @GetMapping("/admin/usuarios")
  @PreAuthorize("hasRole('ADMIN')")
  List<UsuarioResumo> usuarios(@RequestParam(required = false) String busca) {
    return contas.usuarios(busca);
  }

  @PutMapping("/admin/usuarios/{usuarioId}/papeis")
  @PreAuthorize("hasRole('ADMIN')")
  Set<Papel> papeis(
      @PathVariable UUID usuarioId, @Valid @RequestBody PapeisRequest r, HttpServletRequest req) {
    return contas.alterarPapeis(
        UsuarioAtual.atual().id(), usuarioId, r.papeis(), AuthController.ip(req));
  }

  @GetMapping("/admin/auditoria")
  @PreAuthorize("hasRole('ADMIN')")
  List<Auditoria> auditoria(
      @RequestParam(required = false) UUID usuarioId,
      @RequestParam(required = false) String tipo,
      @RequestParam(defaultValue = "0") int pagina) {
    return repo.auditoria(usuarioId, tipo == null || tipo.isBlank() ? null : tipo, pagina, 50);
  }

  @GetMapping("/organizador/operadores")
  @PreAuthorize("hasRole('ORGANIZADOR')")
  List<UsuarioResumo> operadores() {
    return contas.operadores();
  }

  @ExceptionHandler(RegraIamException.class)
  ResponseEntity<ProblemDetail> regra(RegraIamException e) {
    int status =
        switch (e.codigo()) {
          case "NAO_ENCONTRADO" -> 404;
          case "CONFLITO", "TRANSICAO_INVALIDA", "SOLICITACAO_EXISTENTE" -> 409;
          default -> 422;
        };
    ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status), e.getMessage());
    p.setProperty("codigo", e.codigo());
    return ResponseEntity.status(status).body(p);
  }

  private SolicitacaoView view(SolicitacaoOrganizador s) {
    UsuarioResumo u = repo.usuario(s.usuarioId()).orElse(null);
    return new SolicitacaoView(
        s.usuarioId(),
        u == null ? null : u.nome(),
        u == null ? null : u.email(),
        s.razaoSocial(),
        s.documento(),
        s.estado(),
        s.motivo(),
        s.atualizadoEm());
  }

  private static Set<Papel> papeis(UsuarioAtual u) {
    java.util.EnumSet<Papel> r = java.util.EnumSet.noneOf(Papel.class);
    u.papeis().forEach(p -> Papel.deKeycloak(p.replace("ROLE_", "")).ifPresent(r::add));
    return r;
  }
}
