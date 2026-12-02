package br.pucrs.pulsepass.ticket.adapters.in.web;

import br.pucrs.pulsepass.commons.security.UsuarioAtual;
import br.pucrs.pulsepass.commons.web.ApiException;
import br.pucrs.pulsepass.ticket.adapters.out.pdf.GeradorPdfOpenPdf;
import br.pucrs.pulsepass.ticket.application.ValidarIngresso;
import br.pucrs.pulsepass.ticket.application.port.Portas.ArmazenamentoPdf;
import br.pucrs.pulsepass.ticket.application.port.Portas.EventoProjecao;
import br.pucrs.pulsepass.ticket.application.port.Portas.Ingresso;
import br.pucrs.pulsepass.ticket.application.port.Portas.IngressoRepositorio;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** "Meus ingressos" (US26) e portaria (US29, US30). */
@RestController
public class IngressoController {

  private final IngressoRepositorio repo;
  private final ArmazenamentoPdf armazenamento;
  private final ValidarIngresso validar;

  public IngressoController(
      IngressoRepositorio repo, ArmazenamentoPdf armazenamento, ValidarIngresso validar) {
    this.repo = repo;
    this.armazenamento = armazenamento;
    this.validar = validar;
  }

  /** Ingresso na resposta (sem dados de pagamento). */
  public record IngressoView(
      UUID id,
      UUID pedidoId,
      UUID eventoId,
      String eventoNome,
      Instant eventoInicio,
      String setorAssento,
      String titular,
      String codigo,
      String estado,
      Instant emitidoEm,
      Instant utilizadoEm,
      boolean pdfDisponivel) {}

  /** Pedido de validação. */
  public record ValidacaoRequest(@NotNull UUID eventoId, @NotBlank String qr) {}

  @GetMapping("/ingressos")
  @PreAuthorize("hasRole('CLIENTE')")
  List<IngressoView> meus() {
    return repo.doTitular(UsuarioAtual.atual().id()).stream().map(this::view).toList();
  }

  @GetMapping("/ingressos/{id}/pdf")
  @PreAuthorize("hasRole('CLIENTE')")
  ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
    Ingresso i = doDono(id);
    if (i.caminhoPdf() == null) {
      throw ApiException.conflito("PDF_PENDENTE", "O PDF ainda está sendo gerado");
    }
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"ingresso-" + i.codigo() + ".pdf\"")
        .body(armazenamento.ler(i.caminhoPdf()));
  }

  /** PNG do QR para exibir na tela "Meus ingressos". */
  @GetMapping("/ingressos/{id}/qr")
  @PreAuthorize("hasRole('CLIENTE')")
  ResponseEntity<byte[]> qr(@PathVariable UUID id) {
    Ingresso i = doDono(id);
    if (i.qr() == null) {
      throw ApiException.conflito("PDF_PENDENTE", "O ingresso ainda está sendo emitido");
    }
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .body(GeradorPdfOpenPdf.qrPng(i.qr(), 300));
  }

  @GetMapping("/operador/eventos")
  @PreAuthorize("hasRole('OPERADOR')")
  List<EventoProjecao> eventosDoOperador() {
    return repo.eventosDoOperador(UsuarioAtual.atual().id());
  }

  @PostMapping("/validacoes")
  @PreAuthorize("hasRole('OPERADOR')")
  ResponseEntity<ValidarIngresso.Resposta> validar(@Valid @RequestBody ValidacaoRequest r) {
    ValidarIngresso.Resposta resp =
        validar.validar(UsuarioAtual.atual().id(), r.eventoId(), r.qr());
    if (resp.resultado() == br.pucrs.pulsepass.ticket.domain.Validacao.Resultado.NAO_AUTORIZADO) {
      return ResponseEntity.status(403).body(resp);
    }
    return ResponseEntity.ok(resp);
  }

  /** Consulta por código na portaria (US30), restrita aos eventos do operador. */
  @GetMapping("/operador/ingressos")
  @PreAuthorize("hasRole('OPERADOR')")
  IngressoView porCodigo(@RequestParam String codigo) {
    Ingresso i =
        repo.buscarPorCodigo(codigo.trim().toUpperCase(Locale.ROOT))
            .orElseThrow(() -> ApiException.naoEncontrado("Ingresso"));
    if (!repo.operadorVinculado(i.eventoId(), UsuarioAtual.atual().id())) {
      throw ApiException.proibido("Operador não vinculado a este evento");
    }
    return view(i);
  }

  private Ingresso doDono(UUID id) {
    Ingresso i = repo.buscar(id).orElseThrow(() -> ApiException.naoEncontrado("Ingresso"));
    if (!i.titularId().equals(UsuarioAtual.atual().id())) {
      throw ApiException.proibido("Ingresso de outro usuário"); // US26: HTTP 403
    }
    return i;
  }

  private IngressoView view(Ingresso i) {
    var ev = repo.evento(i.eventoId());
    return new IngressoView(
        i.id(),
        i.pedidoId(),
        i.eventoId(),
        ev.map(EventoProjecao::nome).orElse("Evento"),
        ev.map(EventoProjecao::inicio).orElse(null),
        i.setorAssento(),
        i.titularNome(),
        i.codigo(),
        i.estado().name(),
        i.emitidoEm(),
        i.utilizadoEm(),
        i.caminhoPdf() != null);
  }
}
