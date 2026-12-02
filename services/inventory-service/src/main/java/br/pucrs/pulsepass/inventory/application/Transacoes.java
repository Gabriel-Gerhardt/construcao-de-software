package br.pucrs.pulsepass.inventory.application;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Utilitário para efeitos que só podem acontecer depois do commit (invalidação de cache). */
final class Transacoes {

  private Transacoes() {}

  static void aposCommit(Runnable acao) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              acao.run();
            }
          });
    } else {
      acao.run();
    }
  }
}
