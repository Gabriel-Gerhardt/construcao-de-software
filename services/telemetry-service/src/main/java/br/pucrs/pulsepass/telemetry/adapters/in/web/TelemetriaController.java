package br.pucrs.pulsepass.telemetry.adapters.in.web;

import br.pucrs.pulsepass.commons.security.UsuarioAtual;
import br.pucrs.pulsepass.commons.web.ApiException;
import br.pucrs.pulsepass.telemetry.application.ConsultarPaineis;
import br.pucrs.pulsepass.telemetry.application.ConsultarPaineis.PainelEvento;
import br.pucrs.pulsepass.telemetry.application.ConsultarPaineis.PainelPlataforma;
import br.pucrs.pulsepass.telemetry.application.ConsultarPaineis.ResumoEvento;
import br.pucrs.pulsepass.telemetry.application.IngerirNavegacao;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Ingestão (US36), painel do organizador (US34) e painel da plataforma (US35). */
@RestController
public class TelemetriaController {

  private final IngerirNavegacao ingerir;
  private final ConsultarPaineis paineis;
  private final String grafanaUrl;

  public TelemetriaController(
      IngerirNavegacao ingerir,
      ConsultarPaineis paineis,
      @Value("${pulsepass.grafana.url:http://localhost:3000}") String grafanaUrl) {
    this.ingerir = ingerir;
    this.paineis = paineis;
    this.grafanaUrl = grafanaUrl;
  }

  /** Lote de navegação enviado pela SPA. */
  public record LoteRequest(
      @NotNull UUID sessaoAnonima,
      String origem,
      @NotEmpty @Size(max = 50) List<@Valid ItemRequest> eventos) {}

  /** Item do lote. */
  public record ItemRequest(@NotNull String tipo, @NotNull UUID eventoId) {}

  @PostMapping("/telemetria/eventos")
  ResponseEntity<Map<String, Integer>> ingerir(@Valid @RequestBody LoteRequest r) {
    int n =
        ingerir.ingerir(
            r.sessaoAnonima(),
            r.origem(),
            r.eventos().stream()
                .map(i -> new IngerirNavegacao.Item(i.tipo(), i.eventoId()))
                .toList());
    return ResponseEntity.accepted().body(Map.of("aceitos", n));
  }

  @GetMapping("/organizador/painel")
  @PreAuthorize("hasRole('ORGANIZADOR')")
  List<ResumoEvento> meusEventos() {
    return paineis.eventosDoOrganizador(UsuarioAtual.atual().id());
  }

  @GetMapping("/organizador/eventos/{eventoId}/painel")
  @PreAuthorize("hasAnyRole('ORGANIZADOR','ADMIN')")
  PainelEvento painelEvento(@PathVariable UUID eventoId) {
    UsuarioAtual u = UsuarioAtual.atual();
    return paineis
        .painelEvento(eventoId, u.id(), u.papeis().contains("ADMIN"))
        .orElseThrow(() -> ApiException.naoEncontrado("Evento"));
  }

  @GetMapping("/admin/painel")
  @PreAuthorize("hasRole('ADMIN')")
  Map<String, Object> painelPlataforma() {
    PainelPlataforma p = paineis.painelPlataforma();
    return Map.of("negocio", p, "grafanaUrl", grafanaUrl);
  }
}
