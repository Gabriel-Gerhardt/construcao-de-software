package br.pucrs.pulsepass.inventory.adapters.in.web;

import br.pucrs.pulsepass.inventory.application.ConsultarCatalogo;
import br.pucrs.pulsepass.inventory.application.Visoes.AssentoView;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoDetalhe;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoResumo;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Catálogo público de eventos (US14–US17). */
@RestController
public class CatalogoController {

  private final ConsultarCatalogo catalogo;

  public CatalogoController(ConsultarCatalogo catalogo) {
    this.catalogo = catalogo;
  }

  @GetMapping("/eventos")
  List<EventoResumo> listar(
      @RequestParam(required = false) String q, @RequestParam(required = false) String cidade) {
    return catalogo.listar(q, cidade);
  }

  @GetMapping("/eventos/{id}")
  EventoDetalhe detalhe(@PathVariable UUID id) {
    return catalogo.detalhe(id);
  }

  @GetMapping("/eventos/{id}/setores/{setorId}/assentos")
  List<AssentoView> mapa(@PathVariable UUID id, @PathVariable UUID setorId) {
    return catalogo.mapa(id, setorId);
  }
}
