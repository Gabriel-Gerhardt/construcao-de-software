package br.pucrs.pulsepass.inventory.adapters.in.scheduler;

import br.pucrs.pulsepass.inventory.application.GerirReserva;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Varre reservas vencidas a cada 1 s (US19: assento volta à venda em até 5 s após os 10 min).
 * Seguro com várias réplicas por causa do {@code FOR UPDATE SKIP LOCKED}.
 */
@Component
public class ExpiracaoWorker {

  private static final Logger LOG = LoggerFactory.getLogger(ExpiracaoWorker.class);

  private final GerirReserva reservas;

  public ExpiracaoWorker(GerirReserva reservas) {
    this.reservas = reservas;
  }

  @Scheduled(fixedDelayString = "${pulsepass.expiracao.intervalo-ms:1000}")
  public void executar() {
    try {
      int n;
      do {
        n = reservas.expirarVencidas(100);
      } while (n == 100);
    } catch (RuntimeException e) {
      LOG.warn("Falha na varredura de expiração: {}", e.getMessage());
    }
  }
}
