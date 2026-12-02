package br.pucrs.pulsepass.inventory.adapters.in.web;

import br.pucrs.pulsepass.inventory.application.GerirReserva;
import br.pucrs.pulsepass.inventory.application.ReservarAssentos;
import br.pucrs.pulsepass.inventory.application.Visoes.ReservaView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API interna usada pelo Checkout (não passa pelo Gateway). Protegida por token de client
 * credentials do Keycloak com o papel {@code servico_interno}.
 */
@RestController
@RequestMapping("/internal/reservas")
@PreAuthorize("hasRole('SERVICO_INTERNO')")
public class ReservaInternaController {

  private final ReservarAssentos reservar;
  private final GerirReserva gerir;

  public ReservaInternaController(ReservarAssentos reservar, GerirReserva gerir) {
    this.reservar = reservar;
    this.gerir = gerir;
  }

  /** Pedido de reserva. */
  public record ReservaRequest(
      @NotNull UUID pedidoId,
      @NotNull UUID compradorId,
      @NotNull UUID eventoId,
      @NotEmpty List<UUID> assentos) {}

  /** Confirmação ou liberação. */
  public record AcaoRequest(@NotNull UUID pedidoId, String motivo) {}

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  ReservaView reservar(@Valid @RequestBody ReservaRequest r) {
    return reservar.executar(
        new ReservarAssentos.Comando(r.pedidoId(), r.compradorId(), r.eventoId(), r.assentos()));
  }

  @PostMapping("/{id}/confirmacao")
  ReservaView confirmar(@PathVariable UUID id, @Valid @RequestBody AcaoRequest r) {
    return gerir.confirmar(id, r.pedidoId());
  }

  @PostMapping("/{id}/liberacao")
  ReservaView liberar(@PathVariable UUID id, @Valid @RequestBody AcaoRequest r) {
    return gerir.liberar(id, r.pedidoId(), r.motivo() == null ? "CANCELADO_USUARIO" : r.motivo());
  }
}
