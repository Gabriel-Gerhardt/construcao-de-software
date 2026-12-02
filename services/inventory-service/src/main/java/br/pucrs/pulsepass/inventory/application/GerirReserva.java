package br.pucrs.pulsepass.inventory.application;

import br.pucrs.pulsepass.commons.outbox.OutboxWriter;
import br.pucrs.pulsepass.commons.web.ApiException;
import br.pucrs.pulsepass.inventory.application.Visoes.ReservaView;
import br.pucrs.pulsepass.inventory.application.port.CatalogoCache;
import br.pucrs.pulsepass.inventory.application.port.InventarioRepositorio;
import br.pucrs.pulsepass.inventory.domain.PoliticaReserva.EstadoReserva;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code ConfirmarReserva} e {@code LiberarReserva} (documento 1, seção 1.4.1). A confirmação só
 * vence se acontecer antes de {@code expira_em} pelo relógio do banco (ADR-003, invariante I3).
 */
@Service
public class GerirReserva {

  private static final Logger LOG = LoggerFactory.getLogger(GerirReserva.class);

  private final InventarioRepositorio repo;
  private final OutboxWriter outbox;
  private final CatalogoCache cache;
  private final MeterRegistry metricas;

  public GerirReserva(
      InventarioRepositorio repo,
      OutboxWriter outbox,
      CatalogoCache cache,
      MeterRegistry metricas) {
    this.repo = repo;
    this.outbox = outbox;
    this.cache = cache;
    this.metricas = metricas;
  }

  /** Confirma a reserva (assentos VENDIDO). Idempotente: confirmar de novo devolve a mesma. */
  @Transactional
  public ReservaView confirmar(UUID reservaId, UUID pedidoId) {
    ReservaView r = carregar(reservaId, pedidoId);
    if (EstadoReserva.CONFIRMADA.name().equals(r.estado())) {
      return r;
    }
    if (!repo.confirmar(reservaId, pedidoId)) {
      throw ApiException.conflito("RESERVA_EXPIRADA", "Reserva expirada ou liberada");
    }
    repo.venderAssentos(reservaId);
    repo.ajustarLotes(reservaId, true);
    ReservaView confirmada = repo.reserva(reservaId).orElseThrow();
    outbox.gravar(EventosInventario.reserva("ReservaConfirmada", confirmada, null));
    metricas.counter("reservas_confirmadas_total").increment();
    invalidarMapa();
    return confirmada;
  }

  /**
   * Libera uma reserva ATIVA (cancelamento pelo comprador ou falha definitiva de pagamento).
   *
   * @return a reserva no estado final (pode já estar finalizada; operação idempotente)
   */
  @Transactional
  public ReservaView liberar(UUID reservaId, UUID pedidoId, String motivo) {
    ReservaView r = carregar(reservaId, pedidoId);
    if (finalizar(r, EstadoReserva.LIBERADA, false, motivo)) {
      return repo.reserva(reservaId).orElseThrow();
    }
    return r;
  }

  /** Rede de segurança: {@code PedidoExpirado} consumido libera a reserva ainda ATIVA. */
  @Transactional
  public void liberarPorPedido(UUID pedidoId, String motivo) {
    Optional<ReservaView> r = repo.reservaPorPedido(pedidoId);
    r.ifPresent(v -> finalizar(v, EstadoReserva.LIBERADA, false, motivo));
  }

  /**
   * Expira reservas vencidas (US19). Várias réplicas podem executar ao mesmo tempo: {@code FOR
   * UPDATE SKIP LOCKED} garante que cada reserva é expirada por uma só.
   */
  @Transactional
  public int expirarVencidas(int limite) {
    List<UUID> ids = repo.travarReservasVencidas(limite);
    int n = 0;
    for (UUID id : ids) {
      ReservaView r = repo.reserva(id).orElseThrow();
      if (finalizar(r, EstadoReserva.EXPIRADA, true, "TIMEOUT")) {
        n++;
      }
    }
    if (n > 0) {
      metricas.counter("reservas_expiradas_total").increment(n);
      LOG.info("{} reserva(s) expirada(s)", n);
    }
    return n;
  }

  private boolean finalizar(
      ReservaView r, EstadoReserva novo, boolean somenteVencida, String motivo) {
    if (!EstadoReserva.ATIVA.name().equals(r.estado())) {
      return false;
    }
    if (!repo.finalizarAtiva(r.id(), novo, somenteVencida)) {
      return false; // outra transação venceu a corrida (ex.: confirmação no último instante)
    }
    repo.devolverAssentos(r.id());
    repo.ajustarLotes(r.id(), false);
    ReservaView finalizada = repo.reserva(r.id()).orElseThrow();
    String tipo = novo == EstadoReserva.EXPIRADA ? "ReservaExpirada" : "ReservaLiberada";
    outbox.gravar(EventosInventario.reserva(tipo, finalizada, motivo));
    invalidarMapa();
    return true;
  }

  private ReservaView carregar(UUID reservaId, UUID pedidoId) {
    ReservaView r =
        repo.reserva(reservaId).orElseThrow(() -> ApiException.naoEncontrado("Reserva"));
    if (!r.pedidoId().equals(pedidoId)) {
      throw ApiException.proibido("Reserva pertence a outro pedido");
    }
    return r;
  }

  private void invalidarMapa() {
    Transacoes.aposCommit(() -> cache.invalidarPrefixo(ConsultarCatalogo.PREFIXO_MAPA));
  }
}
