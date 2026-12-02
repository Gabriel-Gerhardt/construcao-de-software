package br.pucrs.pulsepass.checkout.application;

import br.pucrs.pulsepass.checkout.application.port.Portas.GatewayPagamento;
import br.pucrs.pulsepass.checkout.application.port.Portas.GatewayPagamento.Resposta;
import br.pucrs.pulsepass.checkout.application.port.Portas.GatewayPagamento.Resultado;
import br.pucrs.pulsepass.checkout.application.port.Portas.IndisponivelException;
import br.pucrs.pulsepass.checkout.application.port.Portas.Inventario;
import br.pucrs.pulsepass.checkout.application.port.Portas.PedidoRepositorio;
import br.pucrs.pulsepass.checkout.application.port.Portas.RecusaNegocioException;
import br.pucrs.pulsepass.checkout.domain.Pagamento;
import br.pucrs.pulsepass.checkout.domain.Pagamento.Estado;
import br.pucrs.pulsepass.checkout.domain.Pedido;
import br.pucrs.pulsepass.checkout.domain.PrazoEsgotadoException;
import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.commons.web.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Pagamento em duas fases (ADR-003): Reservado → Aguardando, autoriza no gateway, confirma a
 * reserva no Inventário (decisão final de venda, pelo relógio do banco do Inventário), captura e
 * Aguardando → Pago + {@code PagamentoConfirmado} na Outbox, na mesma transação. Se a reserva
 * expirou antes da confirmação, a autorização é cancelada e o pedido expira (PAGAMENTO_TARDIO).
 *
 * <p>Cada passo é idempotente (mesmo {@code pagamentoId} no gateway; confirmação idempotente no
 * Inventário), por isso a {@link ReconciliacaoWorker} pode retomar o fluxo após uma queda.
 */
@Service
public class PagarPedido {

  private static final Logger LOG = LoggerFactory.getLogger(PagarPedido.class);

  private final PedidoRepositorio repo;
  private final GatewayPagamento gateway;
  private final Inventario inventario;
  private final TransicoesPedido transicoes;
  private final Clock clock;
  private final MeterRegistry metricas;

  public PagarPedido(
      PedidoRepositorio repo,
      GatewayPagamento gateway,
      Inventario inventario,
      TransicoesPedido transicoes,
      Clock clock,
      MeterRegistry metricas) {
    this.repo = repo;
    this.gateway = gateway;
    this.inventario = inventario;
    this.transicoes = transicoes;
    this.clock = clock;
    this.metricas = metricas;
  }

  /** Inicia (ou retoma) o pagamento do pedido do comprador. */
  public Pedido executar(UUID pedidoId, UUID compradorId, String cartaoFinal) {
    Pedido atual = repo.buscar(pedidoId).orElseThrow(() -> ApiException.naoEncontrado("Pedido"));
    if (!atual.pertenceA(compradorId)) {
      throw ApiException.proibido("Pedido de outro comprador");
    }
    switch (atual.estado()) {
      case PAGO:
        return atual;
      case EXPIRADO:
        throw ApiException.conflito("PEDIDO_EXPIRADO", "Sua reserva expirou");
      case CRIADO:
        throw ApiException.conflito("PEDIDO_SEM_RESERVA", "Pedido ainda sem reserva");
      default:
        break;
    }
    Pagamento pagamento = iniciar(atual);
    return processar(pedidoId, pagamento, cartaoFinal);
  }

  /** Reservado → Aguardando + pagamento AUTORIZANDO, ou retoma o pagamento em curso. */
  private Pagamento iniciar(Pedido atual) {
    if (atual.estado() == Pedido.Estado.AGUARDANDO) {
      return repo.pagamentoAtivo(atual.id())
          .orElseThrow(
              () -> ApiException.conflito("EM_PROCESSAMENTO", "Pagamento em processamento"));
    }
    Pagamento[] criado = new Pagamento[1];
    try {
      transicoes.aplicar(
          atual.id(),
          p -> {
            p.iniciarPagamento(transicoes.agora());
            criado[0] =
                new Pagamento(
                    UuidV7.gerar(clock), p.id(), Estado.AUTORIZANDO, p.totalCentavos(), null);
            repo.inserirPagamento(criado[0]);
            return List.of(
                transicoes.evento(
                    "PagamentoIniciado", p, Map.of("pagamentoId", criado[0].id().toString())));
          });
    } catch (PrazoEsgotadoException e) {
      throw ApiException.conflito("RESERVA_EXPIRADA", "Sua reserva expirou");
    }
    return criado[0];
  }

  /**
   * Continua o fluxo a partir do estado do pagamento.
   *
   * @param cartaoFinal final do cartão simulado; {@code null} na reconciliação (só consulta)
   */
  Pedido processar(UUID pedidoId, Pagamento pagamento, String cartaoFinal) {
    try {
      Pagamento pg = pagamento;
      if (pg.estado() == Estado.AUTORIZANDO) {
        Resposta r =
            cartaoFinal == null
                ? gateway.consultar(pg.id())
                : gateway.autorizar(pg.id(), pg.valorCentavos(), cartaoFinal);
        if (r.resultado() == Resultado.RECUSADO || r.resultado() == Resultado.DESCONHECIDO) {
          return recusar(pedidoId, pg, r.referencia(), r.resultado() == Resultado.RECUSADO);
        }
        if (!repo.mudarPagamento(pg.id(), Estado.AUTORIZANDO, Estado.AUTORIZADO, r.referencia())) {
          // A expiração venceu a corrida enquanto autorizávamos: desfaz a autorização.
          cancelarNoGateway(pg.id());
          throw ApiException.conflito("RESERVA_EXPIRADA", "Sua reserva expirou");
        }
        pg =
            new Pagamento(
                pg.id(), pg.pedidoId(), Estado.AUTORIZADO, pg.valorCentavos(), r.referencia());
      }

      Pedido pedido = repo.buscar(pedidoId).orElseThrow();
      if (pg.estado() == Estado.AUTORIZADO) {
        try {
          inventario.confirmar(pedido.reservaId(), pedido.id());
        } catch (RecusaNegocioException e) {
          return pagamentoTardio(pedidoId, pg);
        }
        gateway.capturar(pg.id());
      }

      final Pagamento confirmado = pg;
      Pedido pago =
          transicoes.aplicar(
              pedidoId,
              p -> {
                if (p.estado() == Pedido.Estado.PAGO) {
                  return List.of();
                }
                if (confirmado.estado() == Estado.AUTORIZADO) {
                  repo.mudarPagamento(confirmado.id(), Estado.AUTORIZADO, Estado.CAPTURADO, null);
                }
                p.confirmarPagamento();
                return List.of(
                    transicoes.pagamentoConfirmado(p, repo.comprador(p.id()).orElse(null)));
              });
      metricas.counter("pedidos_pagos_total").increment();
      return pago;
    } catch (IndisponivelException e) {
      // Pedido continua Aguardando; a ReconciliacaoWorker resolve sem nova cobrança (US24).
      LOG.warn("Pagamento do pedido {} pendente: {}", pedidoId, e.getMessage());
      throw new ApiException(503, "GATEWAY_INDISPONIVEL", "Tente novamente em instantes");
    }
  }

  /** Gateway recusou: Aguardando → Reservado (prazo original mantido), US24. */
  private Pedido recusar(UUID pedidoId, Pagamento pg, String referencia, boolean avisar) {
    Pedido p =
        transicoes.aplicar(
            pedidoId,
            pedido -> {
              repo.mudarPagamento(pg.id(), Estado.AUTORIZANDO, Estado.RECUSADO, referencia);
              if (pedido.estado() != Pedido.Estado.AGUARDANDO) {
                return List.of();
              }
              pedido.registrarRecusa(transicoes.agora());
              List<DomainEvent> evs = new ArrayList<>();
              evs.add(
                  transicoes.evento(
                      "PagamentoRecusado", pedido, Map.of("pagamentoId", pg.id().toString())));
              if (pedido.estado() == Pedido.Estado.EXPIRADO) {
                evs.add(transicoes.evento("PedidoExpirado", pedido, null));
              }
              return evs;
            });
    metricas.counter("pagamentos_recusados_total").increment();
    if (avisar) {
      throw new ApiException(402, "PAGAMENTO_RECUSADO", "Pagamento recusado");
    }
    return p;
  }

  /** A reserva expirou antes da confirmação: cancela a autorização; pedido Expirado. */
  private Pedido pagamentoTardio(UUID pedidoId, Pagamento autorizado) {
    cancelarNoGateway(autorizado.id());
    transicoes.aplicar(
        pedidoId,
        p -> {
          repo.mudarPagamento(autorizado.id(), Estado.AUTORIZADO, Estado.CANCELADO, null);
          if (p.estado().finalizado()) {
            return List.of(); // o consumidor de ReservaExpirada já expirou o pedido
          }
          p.expirar(Pedido.Motivo.PAGAMENTO_TARDIO);
          return List.of(
              transicoes.evento("PedidoExpirado", p, null),
              transicoes.evento(
                  "EstornoSolicitado", p, Map.of("pagamentoId", autorizado.id().toString())));
        });
    metricas.counter("pagamentos_tardios_total").increment();
    throw ApiException.conflito("RESERVA_EXPIRADA", "Sua reserva expirou antes da confirmação");
  }

  void cancelarNoGateway(UUID pagamentoId) {
    try {
      gateway.cancelar(pagamentoId);
    } catch (RuntimeException e) {
      LOG.warn("Cancelamento da autorização {} ficou pendente: {}", pagamentoId, e.getMessage());
    }
  }
}
