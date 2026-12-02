package br.pucrs.pulsepass.commons.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publica no Kafka os registros pendentes da outbox, em ordem de {@code id} (documento 3, seção
 * 3.4).
 *
 * <ul>
 *   <li>Um relay ativo por serviço: cada ciclo tenta {@code pg_try_advisory_xact_lock}; réplicas
 *       que não obtêm o lock pulam o ciclo.
 *   <li>Se um envio falha, o lote para naquele registro: os seguintes não passam na frente.
 *   <li>Se o relay cair entre o ack do Kafka e o UPDATE, o evento é republicado com o mesmo {@code
 *       eventId}; os consumidores deduplicam pela Inbox.
 * </ul>
 */
public class OutboxRelay {

  private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);
  private static final int LOTE = 100;

  private final JdbcClient jdbc;
  private final TransactionTemplate tx;
  private final KafkaTemplate<String, String> kafka;
  private final long lockId;
  private final AtomicLong pendentes = new AtomicLong();
  private volatile long proximaTentativaMillis;
  private volatile long backoffMillis = 0;

  public OutboxRelay(
      JdbcClient jdbc,
      TransactionTemplate tx,
      KafkaTemplate<String, String> kafka,
      long lockId,
      MeterRegistry registry) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.kafka = kafka;
    this.lockId = lockId;
    Gauge.builder("outbox_pendentes", pendentes, AtomicLong::get)
        .description("Eventos ainda não publicados no Kafka")
        .register(registry);
  }

  private record Pendente(long id, String eventId, String topico, String chave, String tipo,
      String payload) {}

  @Scheduled(fixedDelayString = "${pulsepass.outbox.intervalo-ms:200}")
  public void publicarPendentes() {
    if (System.currentTimeMillis() < proximaTentativaMillis) {
      return;
    }
    try {
      Integer publicados = tx.execute(status -> ciclo());
      if (publicados != null && publicados >= 0) {
        backoffMillis = 0;
      }
    } catch (RuntimeException e) {
      // Broker fora: backoff exponencial até 30 s; os registros continuam pendentes (RNF06).
      backoffMillis = backoffMillis == 0 ? 500 : Math.min(backoffMillis * 2, 30_000);
      proximaTentativaMillis = System.currentTimeMillis() + backoffMillis;
      LOG.warn("Outbox relay falhou; nova tentativa em {} ms: {}", backoffMillis, e.getMessage());
    }
  }

  /** Executa um ciclo de publicação. Retorna -1 se outra réplica é a líder. */
  int ciclo() {
    Boolean lider =
        jdbc.sql("SELECT pg_try_advisory_xact_lock(:id)")
            .param("id", lockId)
            .query(Boolean.class)
            .single();
    if (!Boolean.TRUE.equals(lider)) {
      return -1;
    }
    List<Pendente> lote =
        jdbc.sql(
                "SELECT id, event_id::text AS event_id, topico, chave, tipo, payload::text AS payload "
                    + "FROM outbox WHERE publicado_em IS NULL ORDER BY id LIMIT :lote")
            .param("lote", LOTE)
            .query(
                (rs, i) ->
                    new Pendente(
                        rs.getLong("id"),
                        rs.getString("event_id"),
                        rs.getString("topico"),
                        rs.getString("chave"),
                        rs.getString("tipo"),
                        rs.getString("payload")))
            .list();
    List<Long> enviados = new ArrayList<>();
    for (Pendente p : lote) {
      ProducerRecord<String, String> rec = new ProducerRecord<>(p.topico(), p.chave(), p.payload());
      rec.headers().add("eventId", p.eventId().getBytes(StandardCharsets.UTF_8));
      rec.headers().add("tipo", p.tipo().getBytes(StandardCharsets.UTF_8));
      try {
        kafka.send(rec).get(10, TimeUnit.SECONDS);
        enviados.add(p.id());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      } catch (Exception e) {
        // Para o lote: a ordem por id é preservada.
        marcarPublicados(enviados);
        pendentes.set(contarPendentes());
        throw new IllegalStateException("Falha ao publicar evento " + p.eventId(), e);
      }
    }
    marcarPublicados(enviados);
    pendentes.set(contarPendentes());
    return enviados.size();
  }

  private void marcarPublicados(List<Long> ids) {
    if (ids.isEmpty()) {
      return;
    }
    jdbc.sql("UPDATE outbox SET publicado_em = :agora WHERE id IN (:ids)")
        .param("agora", Timestamp.from(Instant.now()))
        .param("ids", ids)
        .update();
  }

  private long contarPendentes() {
    return jdbc.sql("SELECT count(*) FROM outbox WHERE publicado_em IS NULL")
        .query(Long.class)
        .single();
  }

  /** Limpeza diária dos publicados há mais de 7 dias (documento 3, seção 3.4). */
  @Scheduled(cron = "${pulsepass.outbox.limpeza-cron:0 30 3 * * *}")
  public void limpar() {
    int apagados =
        jdbc.sql("DELETE FROM outbox WHERE publicado_em < now() - interval '7 days'").update();
    int inbox =
        jdbc.sql(
                "DELETE FROM mensagem_processada WHERE processado_em < now() - interval '14 days'")
            .update();
    LOG.info("Limpeza: {} registros de outbox e {} de inbox removidos", apagados, inbox);
  }
}
