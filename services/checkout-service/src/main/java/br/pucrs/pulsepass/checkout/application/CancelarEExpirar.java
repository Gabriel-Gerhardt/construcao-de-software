package br.pucrs.pulsepass.checkout.application;

import br.pucrs.pulsepass.checkout.application.port.Portas.Inventario;
import br.pucrs.pulsepass.checkout.application.port.Portas.PedidoRepositorio;
import br.pucrs.pulsepass.checkout.domain.Pagamento;
import br.pucrs.pulsepass.checkout.domain.Pedido;
import br.pucrs.pulsepass.commons.web.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** {@code CancelarPedido} (US20b) e {@code AplicarExpiracao} (US19, US21). */
@Service
public class CancelarEExpirar {

  private static final Logger LOG = LoggerFactory.getLogger(CancelarEExpirar.class);

  private final PedidoRepositorio repo;
  private final Inventario inventario;
  private final TransicoesPedido transicoes;
  private final PagarPedido pagar;
  private final MeterRegistry metricas;

  public CancelarEExpirar(
      PedidoRepositorio repo,
      Inventario inventario,
      TransicoesPedido transicoes,
      PagarPedido pagar,
      MeterRegistry metricas) {
    this.repo = repo;
    this.inventario = inventario;
    this.transicoes = transicoes;
    this.pagar = pagar;
    this.metricas = metricas;
  }

  /**
   * Comprador desiste antes de pagar: Reservado → Expirado (CANCELADO_USUARIO) e assentos
   * devolvidos. Se o Inventário estiver fora, o {@code PedidoExpirado} na Outbox faz o consumidor
   * {@code inv-pedidos} liberar depois.
   */
  public Pedido cancelar(UUID pedidoId, UUID compradorId) {
    Pedido atual = repo.buscar(pedidoId).orElseThrow(() -> ApiException.naoEncontrado("Pedido"));
    if (!atual.pertenceA(compradorId)) {
      throw ApiException.proibido("Pedido de outro comprador");
    }
    if (atual.estado() == Pedido.Estado.EXPIRADO) {
      return atual;
    }
    if (atual.estado() != Pedido.Estado.RESERVADO) {
      throw ApiException.conflito("NAO_CANCELAVEL", "Só pedidos reservados podem ser cancelados");
    }
    Pedido expirado =
        transicoes.aplicar(
            pedidoId,
            p -> {
              p.expirar(Pedido.Motivo.CANCELADO_USUARIO);
              return List.of(transicoes.evento("PedidoExpirado", p, null));
            });
    try {
      inventario.liberar(expirado.reservaId(), expirado.id(), "CANCELADO_USUARIO");
    } catch (RuntimeException e) {
      LOG.warn(
          "Liberação síncrona falhou para o pedido {}; fica a cargo do consumidor: {}",
          pedidoId,
          e.getMessage());
    }
    return expirado;
  }

  /**
   * Consome {@code ReservaExpirada}: pedido não pago vai a Expirado. Evento sobre pedido Pago é
   * ignorado e registrado (transição inválida, US21).
   */
  public void aplicarExpiracao(UUID pedidoId) {
    Optional<Pedido> atual = repo.buscar(pedidoId);
    if (atual.isEmpty()) {
      return;
    }
    if (atual.get().estado().finalizado()) {
      if (atual.get().estado() == Pedido.Estado.PAGO) {
        metricas
            .counter("fsm_transicao_invalida_total", "de", "PAGO", "para", "EXPIRADO")
            .increment();
        LOG.info("ReservaExpirada ignorada: pedido {} já está Pago", pedidoId);
      }
      return;
    }
    UUID[] cancelarAutorizacao = new UUID[1];
    transicoes.aplicar(
        pedidoId,
        p -> {
          if (p.estado().finalizado()) {
            return List.of();
          }
          Pedido.Motivo motivo = Pedido.Motivo.TIMEOUT;
          List<br.pucrs.pulsepass.commons.events.DomainEvent> evs = new ArrayList<>();
          Optional<Pagamento> pg = repo.pagamentoAtivo(p.id());
          if (pg.isPresent()) {
            Pagamento.Estado de = pg.get().estado();
            repo.mudarPagamento(pg.get().id(), de, Pagamento.Estado.CANCELADO, null);
            if (de == Pagamento.Estado.AUTORIZADO) {
              motivo = Pedido.Motivo.PAGAMENTO_TARDIO;
              cancelarAutorizacao[0] = pg.get().id();
            }
          }
          p.expirar(motivo);
          evs.add(transicoes.evento("PedidoExpirado", p, null));
          if (cancelarAutorizacao[0] != null) {
            evs.add(
                transicoes.evento(
                    "EstornoSolicitado",
                    p,
                    Map.of("pagamentoId", cancelarAutorizacao[0].toString())));
          }
          return evs;
        });
    if (cancelarAutorizacao[0] != null) {
      pagar.cancelarNoGateway(cancelarAutorizacao[0]);
    }
    metricas.counter("pedidos_expirados_total").increment();
  }
}
