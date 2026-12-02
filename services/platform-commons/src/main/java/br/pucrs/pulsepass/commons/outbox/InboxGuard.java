package br.pucrs.pulsepass.commons.outbox;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Deduplicação no consumo (Inbox, RNF07, documento 3, seção 3.6). O registro {@code (grupo,
 * eventId)} é gravado na <b>mesma transação</b> do efeito; se já existir, o evento é duplicado.
 */
public class InboxGuard {

  private final JdbcClient jdbc;

  public InboxGuard(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Tenta registrar o evento como processado.
   *
   * @return {@code true} se é a primeira vez (o chamador deve aplicar o efeito); {@code false} se é
   *     duplicata (o chamador deve apenas confirmar o offset)
   */
  public boolean primeiraVez(String grupo, UUID eventId) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("InboxGuard exige transação ativa junto com o efeito");
    }
    int linhas =
        jdbc.sql(
                "INSERT INTO mensagem_processada (grupo, event_id, processado_em) "
                    + "VALUES (:grupo, :eventId, now()) ON CONFLICT DO NOTHING")
            .param("grupo", grupo)
            .param("eventId", eventId)
            .update();
    return linhas == 1;
  }
}
