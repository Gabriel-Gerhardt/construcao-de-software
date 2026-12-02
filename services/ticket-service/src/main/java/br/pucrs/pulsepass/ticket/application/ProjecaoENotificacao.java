package br.pucrs.pulsepass.ticket.application;

import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.ticket.application.port.Portas.ArmazenamentoPdf;
import br.pucrs.pulsepass.ticket.application.port.Portas.CanalNotificacao;
import br.pucrs.pulsepass.ticket.application.port.Portas.EventoProjecao;
import br.pucrs.pulsepass.ticket.application.port.Portas.Ingresso;
import br.pucrs.pulsepass.ticket.application.port.Portas.IngressoRepositorio;
import com.fasterxml.jackson.databind.JsonNode;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Projeção do catálogo ({@code tkt-catalogo}) e envio de comprovantes ({@code tkt-email}, US27).
 */
@Service
public class ProjecaoENotificacao {

  private final IngressoRepositorio repo;
  private final ArmazenamentoPdf armazenamento;
  private final List<CanalNotificacao> canais;
  private final Clock clock;
  private final MeterRegistry metricas;

  public ProjecaoENotificacao(
      IngressoRepositorio repo,
      ArmazenamentoPdf armazenamento,
      List<CanalNotificacao> canais,
      Clock clock,
      MeterRegistry metricas) {
    this.repo = repo;
    this.armazenamento = armazenamento;
    this.canais = canais;
    this.clock = clock;
    this.metricas = metricas;
  }

  /** Aplica {@code EventoPublicado}, {@code EventoEncerrado} e {@code OperadoresAtribuidos}. */
  @Transactional
  public void aplicarCatalogo(EventEnvelope ev) {
    UUID eventoId = ev.uuid("eventoId");
    JsonNode d = ev.dados();
    switch (ev.tipo()) {
      case "EventoPublicado", "EventoEncerrado" ->
          repo.salvarEvento(
              new EventoProjecao(
                  eventoId,
                  ev.uuidOuNulo("organizadorId"),
                  d.path("nome").asText("Evento"),
                  d.hasNonNull("inicio") ? Instant.parse(d.get("inicio").asText()) : null,
                  d.path("localNome").asText(""),
                  d.path("cidade").asText(""),
                  "EventoPublicado".equals(ev.tipo()) ? "PUBLICADO" : "ENCERRADO"));
      case "OperadoresAtribuidos" -> {
        if (repo.evento(eventoId).isEmpty()) {
          repo.salvarEvento(
              new EventoProjecao(
                  eventoId,
                  ev.uuidOuNulo("organizadorId"),
                  d.path("nome").asText("Evento"),
                  null,
                  "",
                  "",
                  "RASCUNHO"));
        }
        List<UUID> ops = new ArrayList<>();
        for (JsonNode o : d.path("operadores")) {
          ops.add(UUID.fromString(o.get("id").asText()));
        }
        repo.substituirOperadores(eventoId, ops);
      }
      default -> {
        // LoteAlterado e tipos futuros não interessam a esta projeção
      }
    }
  }

  /**
   * Envia o comprovante por todos os canais "push" configurados. Idempotente por {@code (ingresso,
   * canal)}: uma notificação ENVIADA não é reenviada. O {@code Message-ID} é estável.
   */
  public void enviarComprovante(UUID ingressoId) {
    Ingresso i = repo.buscar(ingressoId).orElseThrow();
    if (i.caminhoPdf() == null) {
      throw new IllegalStateException("Ingresso ainda sem PDF: " + ingressoId);
    }
    String eventoNome =
        repo.evento(i.eventoId()).map(EventoProjecao::nome).orElse("Evento PulsePass");
    for (CanalNotificacao canal : canais) {
      String messageId = "<" + ingressoId + "." + canal.nome().toLowerCase() + "@pulsepass.local>";
      String estado =
          repo.prepararNotificacao(UuidV7.gerar(clock), ingressoId, canal.nome(), messageId);
      if ("ENVIADA".equals(estado)) {
        continue;
      }
      try {
        canal.enviar(i, eventoNome, armazenamento.ler(i.caminhoPdf()), messageId);
        repo.concluirNotificacao(ingressoId, canal.nome(), true);
        metricas
            .counter("notificacoes_total", "canal", canal.nome(), "resultado", "enviada")
            .increment();
      } catch (RuntimeException e) {
        repo.concluirNotificacao(ingressoId, canal.nome(), false);
        metricas
            .counter("notificacoes_total", "canal", canal.nome(), "resultado", "falha")
            .increment();
        throw e; // o consumidor repete com backoff e, após 3 falhas, envia à DLQ
      }
    }
  }
}
