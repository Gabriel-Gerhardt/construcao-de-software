package br.pucrs.pulsepass.commons.outbox;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.UuidV7;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Grava eventos de domínio na tabela {@code outbox} <b>na mesma transação</b> da mudança de estado
 * (Transactional Outbox, RNF06, US23). Nenhum caso de uso escreve diretamente no Kafka.
 */
public class OutboxWriter {

  private final JdbcClient jdbc;
  private final ObjectMapper mapper;
  private final String produtor;
  private final Clock clock;

  public OutboxWriter(JdbcClient jdbc, ObjectMapper mapper, String produtor, Clock clock) {
    this.jdbc = jdbc;
    this.mapper = mapper;
    this.produtor = produtor;
    this.clock = clock;
  }

  /**
   * Insere o evento na outbox. Exige transação ativa: sem ela, o estado e o evento poderiam ser
   * gravados separadamente, que é exatamente o dilema da escrita dupla.
   *
   * @return o envelope gravado (útil em testes)
   */
  public EventEnvelope gravar(DomainEvent evento, UUID causationId) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException(
          "OutboxWriter exige transação ativa (estado e evento na mesma transação ACID)");
    }
    EventEnvelope env =
        new EventEnvelope(
            UuidV7.gerar(clock),
            evento.tipo(),
            1,
            Instant.now(clock),
            produtor,
            evento.agregadoId(),
            evento.agregadoVersao(),
            evento.correlationId(),
            causationId,
            null,
            mapper.valueToTree(evento.dados()));
    String json;
    try {
      json = mapper.writeValueAsString(env);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Falha ao serializar evento " + evento.tipo(), e);
    }
    jdbc.sql(
            "INSERT INTO outbox (event_id, topico, chave, tipo, payload, criado_em) "
                + "VALUES (:eventId, :topico, :chave, :tipo, CAST(:payload AS jsonb), :criadoEm)")
        .param("eventId", env.eventId())
        .param("topico", evento.topico())
        .param("chave", evento.chave())
        .param("tipo", evento.tipo())
        .param("payload", json)
        .param("criadoEm", java.sql.Timestamp.from(env.ocorridoEm()))
        .update();
    return env;
  }

  public EventEnvelope gravar(DomainEvent evento) {
    return gravar(evento, null);
  }
}
