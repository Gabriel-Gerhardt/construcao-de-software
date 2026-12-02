package br.pucrs.pulsepass.checkout.adapters.in.web;

import br.pucrs.pulsepass.checkout.application.CancelarEExpirar;
import br.pucrs.pulsepass.checkout.application.CriarPedidoComReserva;
import br.pucrs.pulsepass.checkout.application.PagarPedido;
import br.pucrs.pulsepass.checkout.application.port.Portas.Comprador;
import br.pucrs.pulsepass.checkout.application.port.Portas.PedidoRepositorio;
import br.pucrs.pulsepass.checkout.domain.Pagamento;
import br.pucrs.pulsepass.checkout.domain.Pedido;
import br.pucrs.pulsepass.commons.security.UsuarioAtual;
import br.pucrs.pulsepass.commons.web.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** API de pedidos do comprador (EP6). POSTs exigem {@code Idempotency-Key} (filtro). */
@RestController
@RequestMapping("/pedidos")
@PreAuthorize("hasRole('CLIENTE')")
public class PedidoController {

  private final CriarPedidoComReserva criar;
  private final PagarPedido pagar;
  private final CancelarEExpirar cancelar;
  private final PedidoRepositorio repo;

  public PedidoController(
      CriarPedidoComReserva criar,
      PagarPedido pagar,
      CancelarEExpirar cancelar,
      PedidoRepositorio repo) {
    this.criar = criar;
    this.pagar = pagar;
    this.cancelar = cancelar;
    this.repo = repo;
  }

  /** Novo pedido com reserva de 1 a 6 assentos. */
  public record NovoPedido(@NotNull UUID eventoId, @NotEmpty @Size(max = 6) List<UUID> assentos) {}

  /** Dados do cartão simulado (apenas os 4 dígitos finais; nada real é guardado). */
  public record DadosPagamento(@NotNull @Pattern(regexp = "\\d{4}") String cartaoFinal) {}

  /** Item na resposta. */
  public record ItemView(UUID id, UUID assentoId, String descricao, long precoCentavos) {}

  /** Pedido na resposta. */
  public record PedidoView(
      UUID id,
      UUID eventoId,
      String estado,
      String motivoExpiracao,
      long totalCentavos,
      Instant expiraEm,
      UUID reservaId,
      List<ItemView> itens,
      String ultimoPagamento) {}

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  PedidoView criar(
      @RequestHeader(IdempotencyFilter.CABECALHO) String chave, @Valid @RequestBody NovoPedido r) {
    UsuarioAtual u = UsuarioAtual.atual();
    return view(
        criar.executar(
            new Comprador(u.id(), u.nome(), u.email()), r.eventoId(), r.assentos(), chave));
  }

  @GetMapping
  List<PedidoView> meus() {
    return repo.doComprador(UsuarioAtual.atual().id()).stream().map(this::view).toList();
  }

  @GetMapping("/{id}")
  PedidoView detalhe(@PathVariable UUID id) {
    Pedido p = repo.buscar(id).orElseThrow(() -> ApiException.naoEncontrado("Pedido"));
    if (!p.pertenceA(UsuarioAtual.atual().id())) {
      throw ApiException.proibido("Pedido de outro comprador");
    }
    return view(p);
  }

  @PostMapping("/{id}/pagamento")
  PedidoView pagar(@PathVariable UUID id, @Valid @RequestBody DadosPagamento r) {
    return view(pagar.executar(id, UsuarioAtual.atual().id(), r.cartaoFinal()));
  }

  @PostMapping("/{id}/cancelamento")
  PedidoView cancelar(@PathVariable UUID id) {
    return view(cancelar.cancelar(id, UsuarioAtual.atual().id()));
  }

  private PedidoView view(Pedido p) {
    String ultimo =
        repo.ultimoPagamento(p.id()).map(Pagamento::estado).map(Enum::name).orElse(null);
    return new PedidoView(
        p.id(),
        p.eventoId(),
        p.estado().name(),
        p.motivo() == null ? null : p.motivo().name(),
        p.totalCentavos(),
        p.expiraEm(),
        p.reservaId(),
        p.itens().stream()
            .map(i -> new ItemView(i.id(), i.assentoId(), i.descricao(), i.precoCentavos()))
            .toList(),
        ultimo);
  }
}
