package br.pucrs.pulsepass.commons.kafka;

import br.pucrs.pulsepass.commons.events.Topicos;
import com.fasterxml.jackson.core.JsonProcessingException;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Política de erros dos consumidores (RNF08, documento 3, seção 3.8):
 *
 * <ul>
 *   <li>erro transitório: 3 novas tentativas com backoff 1 s, 2 s, 4 s, parando a partição
 *       (preserva a ordem);
 *   <li>erro permanente (JSON inválido, regra violada): direto para a DLQ;
 *   <li>após as tentativas: publica em {@code <tópico>.dlq} com cabeçalhos de diagnóstico e segue.
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
public class KafkaErrorHandlingConfig {

  @Bean
  DefaultErrorHandler kafkaErrorHandler(
      KafkaTemplate<String, String> template,
      MeterRegistry registry,
      @Value("${spring.application.name}") String servico) {
    DeadLetterPublishingRecoverer recoverer =
        new DeadLetterPublishingRecoverer(
            template,
            (rec, ex) -> {
              registry.counter("kafka_dlq_mensagens_total", "topico", rec.topic()).increment();
              return new TopicPartition(Topicos.dlq(rec.topic()), 0);
            });
    recoverer.setHeadersFunction(
        (rec, ex) -> {
          RecordHeaders h = new RecordHeaders();
          Throwable causa = ex.getCause() != null ? ex.getCause() : ex;
          h.add("x-erro-classe", bytes(causa.getClass().getName()));
          h.add("x-erro-mensagem", bytes(String.valueOf(causa.getMessage())));
          h.add("x-servico", bytes(servico));
          h.add("x-topico-original", bytes(rec.topic()));
          h.add("x-particao", bytes(String.valueOf(rec.partition())));
          h.add("x-offset", bytes(String.valueOf(rec.offset())));
          return h;
        });
    ExponentialBackOff backoff = new ExponentialBackOff(1000L, 2.0);
    backoff.setMaxAttempts(3);
    DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backoff);
    handler.addNotRetryableExceptions(
        JsonProcessingException.class,
        IllegalArgumentException.class,
        EventoInvalidoException.class);
    return handler;
  }

  private static byte[] bytes(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }
}
