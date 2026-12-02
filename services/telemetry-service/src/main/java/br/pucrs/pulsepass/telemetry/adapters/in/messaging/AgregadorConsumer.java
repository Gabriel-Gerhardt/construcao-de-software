package br.pucrs.pulsepass.telemetry.adapters.in.messaging;

import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.telemetry.application.AgregarEventos;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Grupo {@code tel-agregador}: lê todos os tópicos de domínio (documento 3, tabela 3.2). */
@Component
public class AgregadorConsumer {

  private final EnvelopeParser parser;
  private final AgregarEventos agregar;
  private final MeterRegistry metricas;

  public AgregadorConsumer(EnvelopeParser parser, AgregarEventos agregar, MeterRegistry metricas) {
    this.parser = parser;
    this.agregar = agregar;
    this.metricas = metricas;
  }

  @KafkaListener(
      groupId = AgregarEventos.GRUPO,
      topics = {
        Topicos.TELEMETRIA_NAVEGACAO,
        Topicos.INVENTARIO_CATALOGO,
        Topicos.INVENTARIO_RESERVAS,
        Topicos.CHECKOUT_PEDIDOS,
        Topicos.INGRESSOS,
        Topicos.IAM_CONTAS
      })
  public void consumir(String mensagem) {
    if (!agregar.aplicar(parser.ler(mensagem))) {
      metricas.counter("eventos_duplicados_total", "grupo", AgregarEventos.GRUPO).increment();
    }
  }
}
