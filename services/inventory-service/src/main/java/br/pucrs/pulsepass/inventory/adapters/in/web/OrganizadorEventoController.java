package br.pucrs.pulsepass.inventory.adapters.in.web;

import br.pucrs.pulsepass.commons.security.UsuarioAtual;
import br.pucrs.pulsepass.inventory.application.GerenciarEvento;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoDetalhe;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoResumo;
import br.pucrs.pulsepass.inventory.application.Visoes.NovoEvento;
import br.pucrs.pulsepass.inventory.application.Visoes.Operador;
import br.pucrs.pulsepass.inventory.domain.Setor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Gestão de eventos pelo organizador dono (EP3). */
@RestController
@RequestMapping("/organizador/eventos")
@PreAuthorize("hasRole('ORGANIZADOR')")
public class OrganizadorEventoController {

  private final GerenciarEvento eventos;

  public OrganizadorEventoController(GerenciarEvento eventos) {
    this.eventos = eventos;
  }

  /** Corpo de criação de evento. */
  public record EventoRequest(
      @NotBlank @Size(max = 160) String nome,
      String descricao,
      @Size(max = 160) String localNome,
      @NotBlank @Size(max = 80) String cidade,
      @Size(max = 40) String categoria,
      @Size(max = 400) String imagemUrl,
      @NotNull Instant inicio) {}

  /** Corpo de criação de setor (mapa). */
  public record SetorRequest(
      @NotBlank String nome,
      @NotNull Setor.Tipo tipo,
      @Min(0) @Max(26) int fileiras,
      @Min(0) int assentosPorFileira,
      @Min(0) int capacidade) {}

  /** Corpo de criação de lote. */
  public record LoteRequest(
      @NotNull UUID setorId,
      @NotBlank String nome,
      @Positive long precoCentavos,
      @Positive int quantidade,
      @NotNull Instant vendeDe,
      @NotNull Instant vendeAte) {}

  /** Lista de operadores. */
  public record OperadoresRequest(@NotNull List<Operador> operadores) {}

  @GetMapping
  List<EventoResumo> meus() {
    return eventos.meusEventos(UsuarioAtual.atual().id());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Map<String, UUID> criar(@Valid @RequestBody EventoRequest r) {
    UUID id =
        eventos.criar(
            UsuarioAtual.atual().id(),
            new NovoEvento(
                r.nome(),
                r.descricao(),
                r.localNome(),
                r.cidade(),
                r.categoria(),
                r.imagemUrl(),
                r.inicio()));
    return Map.of("id", id);
  }

  @GetMapping("/{id}")
  EventoDetalhe detalhe(@PathVariable UUID id) {
    return eventos.detalheDoDono(id, UsuarioAtual.atual().id());
  }

  @PostMapping("/{id}/setores")
  @ResponseStatus(HttpStatus.CREATED)
  Map<String, UUID> setor(@PathVariable UUID id, @Valid @RequestBody SetorRequest r) {
    return Map.of(
        "id",
        eventos.adicionarSetor(
            id,
            UsuarioAtual.atual().id(),
            r.nome(),
            r.tipo(),
            r.fileiras(),
            r.assentosPorFileira(),
            r.capacidade()));
  }

  @PostMapping("/{id}/lotes")
  @ResponseStatus(HttpStatus.CREATED)
  Map<String, UUID> lote(@PathVariable UUID id, @Valid @RequestBody LoteRequest r) {
    return Map.of(
        "id",
        eventos.adicionarLote(
            id,
            UsuarioAtual.atual().id(),
            r.setorId(),
            r.nome(),
            r.precoCentavos(),
            r.quantidade(),
            r.vendeDe(),
            r.vendeAte()));
  }

  @PostMapping("/{id}/lotes/{loteId}/encerramento")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void encerrarLote(@PathVariable UUID id, @PathVariable UUID loteId) {
    eventos.encerrarLote(id, UsuarioAtual.atual().id(), loteId);
  }

  @PostMapping("/{id}/publicacao")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void publicar(@PathVariable UUID id) {
    eventos.publicar(id, UsuarioAtual.atual().id());
  }

  @PostMapping("/{id}/encerramento")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void encerrar(@PathVariable UUID id) {
    eventos.encerrar(id, UsuarioAtual.atual().id());
  }

  @PutMapping("/{id}/operadores")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void operadores(@PathVariable UUID id, @Valid @RequestBody OperadoresRequest r) {
    eventos.atribuirOperadores(id, UsuarioAtual.atual().id(), r.operadores());
  }
}
