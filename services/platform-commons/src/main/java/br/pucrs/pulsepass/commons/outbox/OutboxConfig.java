package br.pucrs.pulsepass.commons.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registra {@link OutboxWriter}, {@link OutboxRelay} e {@link InboxGuard}. Importada explicitamente
 * pelos serviços que têm banco ({@code @Import(OutboxConfig.class)}).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class OutboxConfig {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  OutboxWriter outboxWriter(
      JdbcClient jdbc,
      ObjectMapper mapper,
      @Value("${spring.application.name}") String produtor,
      Clock clock) {
    return new OutboxWriter(jdbc, mapper, produtor, clock);
  }

  @Bean
  OutboxRelay outboxRelay(
      JdbcClient jdbc,
      PlatformTransactionManager txm,
      KafkaTemplate<String, String> kafka,
      @Value("${spring.application.name}") String produtor,
      MeterRegistry registry) {
    // Identificador do advisory lock derivado do nome do serviço: um líder por serviço.
    long lockId = 0x5050_0000L + Math.abs(produtor.hashCode() % 10_000);
    return new OutboxRelay(jdbc, new TransactionTemplate(txm), kafka, lockId, registry);
  }

  @Bean
  InboxGuard inboxGuard(JdbcClient jdbc) {
    return new InboxGuard(jdbc);
  }
}
