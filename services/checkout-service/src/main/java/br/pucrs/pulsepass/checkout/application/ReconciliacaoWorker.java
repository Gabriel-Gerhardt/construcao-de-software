package br.pucrs.pulsepass.checkout.application;

import br.pucrs.pulsepass.checkout.application.port.Portas.IdempotenciaRepositorio;
import br.pucrs.pulsepass.checkout.application.port.Portas.PedidoRepositorio;
import br.pucrs.pulsepass.checkout.domain.Pagamento;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Resolve pedidos Aguardando parados há mais de 30 s (timeout do gateway, queda do serviço). Nunca
 * cria nova cobrança: consulta o gateway pelo mesmo {@code pagamentoId} e retoma o fluxo.
 */
@Component
public class ReconciliacaoWorker {

  private static final Logger LOG = LoggerFactory.getLogger(ReconciliacaoWorker.class);
  private static final Duration PARADO = Duration.ofSeconds(30);

  private final PedidoRepositorio repo;
  private final IdempotenciaRepositorio idempotencia;
  private final PagarPedido pagar;
  private final Clock clock;

  public ReconciliacaoWorker(
      PedidoRepositorio repo,
      IdempotenciaRepositorio idempotencia,
      PagarPedido pagar,
      Clock clock) {
    this.repo = repo;
    this.idempotencia = idempotencia;
    this.pagar = pagar;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${pulsepass.reconciliacao.intervalo-ms:10000}")
  public void reconciliar() {
    for (UUID pedidoId : repo.aguardandoParados(Instant.now(clock).minus(PARADO), 50)) {
      Optional<Pagamento> pg = repo.pagamentoAtivo(pedidoId);
      if (pg.isEmpty()) {
        continue;
      }
      try {
        pagar.processar(pedidoId, pg.get(), null);
        LOG.info("Pedido {} reconciliado", pedidoId);
      } catch (RuntimeException e) {
        LOG.debug("Reconciliação do pedido {} adiada: {}", pedidoId, e.getMessage());
      }
    }
  }

  /** Remove registros de Idempotency-Key com mais de 24 h (RNF05). */
  @Scheduled(cron = "${pulsepass.idempotencia.limpeza-cron:0 15 * * * *}")
  public void limparIdempotencia() {
    int n = idempotencia.limparExpirados();
    if (n > 0) {
      LOG.info("{} registros de idempotência expirados removidos", n);
    }
  }
}
