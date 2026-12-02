package br.pucrs.pulsepass.checkout.application;

import br.pucrs.pulsepass.checkout.application.port.Portas.Comprador;
import br.pucrs.pulsepass.checkout.application.port.Portas.IndisponivelException;
import br.pucrs.pulsepass.checkout.application.port.Portas.Inventario;
import br.pucrs.pulsepass.checkout.application.port.Portas.PedidoRepositorio;
import br.pucrs.pulsepass.checkout.application.port.Portas.RecusaNegocioException;
import br.pucrs.pulsepass.checkout.domain.Pedido;
import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.commons.web.ApiException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Cria o pedido (Criado) e pede a reserva ao Inventário (Criado → Reservado ou Expirado com motivo
 * FALHA_RESERVA). Idempotente pela Idempotency-Key do comprador.
 */
@Service
public class CriarPedidoComReserva {

  private final PedidoRepositorio repo;
  private final Inventario inventario;
  private final TransicoesPedido transicoes;
  private final Clock clock;

  public CriarPedidoComReserva(
      PedidoRepositorio repo, Inventario inventario, TransicoesPedido transicoes, Clock clock) {
    this.repo = repo;
    this.inventario = inventario;
    this.transicoes = transicoes;
    this.clock = clock;
  }

  public Pedido executar(
      Comprador comprador, UUID eventoId, List<UUID> assentos, String chaveIdempotencia) {
    Optional<Pedido> existente = repo.buscarPorChave(comprador.id(), chaveIdempotencia);
    Pedido pedido =
        existente.orElseGet(
            () -> {
              Pedido novo =
                  Pedido.criar(
                      UuidV7.gerar(clock),
                      comprador.id(),
                      eventoId,
                      assentos == null ? 0 : assentos.size());
              transicoes.emTransacao(
                  () -> {
                    repo.inserir(novo, comprador, chaveIdempotencia);
                    return null;
                  });
              return novo;
            });
    if (pedido.estado() != Pedido.Estado.CRIADO) {
      return pedido; // retomada após queda: o pedido já avançou
    }

    Inventario.Reserva reserva;
    try {
      reserva = inventario.reservar(pedido.id(), comprador.id(), eventoId, assentos);
    } catch (RecusaNegocioException e) {
      expirarPorFalha(pedido.id());
      throw new ApiException(e.status() == 404 ? 404 : 409, e.codigo(), e.getMessage());
    } catch (IndisponivelException e) {
      // Se o Inventário chegou a reservar, o PedidoExpirado faz o consumidor inv-pedidos liberar.
      expirarPorFalha(pedido.id());
      throw new ApiException(503, "INVENTARIO_INDISPONIVEL", "Tente novamente em instantes");
    }

    List<Pedido.Item> itens =
        reserva.itens().stream()
            .map(
                i ->
                    new Pedido.Item(
                        UuidV7.gerar(clock),
                        i.assentoId(),
                        i.loteId(),
                        i.precoCentavos(),
                        i.descricao()))
            .toList();
    return transicoes.aplicar(
        pedido.id(),
        p -> {
          p.reservar(reserva.id(), reserva.expiraEm(), itens);
          return List.of(transicoes.evento("PedidoReservado", p, null));
        });
  }

  private void expirarPorFalha(UUID pedidoId) {
    transicoes.aplicar(
        pedidoId,
        p -> {
          p.expirar(Pedido.Motivo.FALHA_RESERVA);
          return List.of(transicoes.evento("PedidoExpirado", p, null));
        });
  }
}
