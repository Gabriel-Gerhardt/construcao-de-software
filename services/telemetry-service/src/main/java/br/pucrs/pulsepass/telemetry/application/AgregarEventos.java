package br.pucrs.pulsepass.telemetry.application;

import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.outbox.InboxGuard;
import br.pucrs.pulsepass.telemetry.application.port.Portas.EventoTel;
import br.pucrs.pulsepass.telemetry.application.port.Portas.TelemetriaRepositorio;
import br.pucrs.pulsepass.telemetry.domain.Contabilizacao;
import br.pucrs.pulsepass.telemetry.domain.Contabilizacao.Incremento;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumidor {@code tel-agregador}: soma cada evento uma única vez (Inbox) nos agregados por minuto
 * e por lote (US34, US35, US36).
 */
@Service
public class AgregarEventos {

  public static final String GRUPO = "tel-agregador";

  private final TelemetriaRepositorio repo;
  private final InboxGuard inbox;

  public AgregarEventos(TelemetriaRepositorio repo, InboxGuard inbox) {
    this.repo = repo;
    this.inbox = inbox;
  }

  /**
   * @return {@code false} se o evento já tinha sido contado
   */
  @Transactional
  public boolean aplicar(EventEnvelope ev) {
    if (!inbox.primeiraVez(GRUPO, ev.eventId())) {
      return false;
    }
    JsonNode d = ev.dados();
    switch (ev.tipo()) {
      case "EventoPublicado", "EventoEncerrado" -> {
        UUID eventoId = ev.uuid("eventoId");
        repo.salvarEvento(
            new EventoTel(
                eventoId,
                ev.uuidOuNulo("organizadorId"),
                d.path("nome").asText("Evento"),
                d.hasNonNull("inicio") ? Instant.parse(d.get("inicio").asText()) : null,
                d.path("capacidade").asInt(0),
                "EventoPublicado".equals(ev.tipo()) ? "PUBLICADO" : "ENCERRADO"));
        for (JsonNode l : d.path("lotes")) {
          repo.salvarLote(
              UUID.fromString(l.get("loteId").asText()),
              eventoId,
              l.path("nome").asText("Lote"),
              l.path("quantidade").asInt(0));
        }
        return true;
      }
      case "OrganizadorAprovado", "OrganizadorBloqueado" -> {
        repo.contarOrganizador(ev.tipo());
        return true;
      }
      default -> {
        // contadores do funil abaixo
      }
    }
    int itens = d == null ? 0 : d.path("itens").size();
    Incremento inc =
        Contabilizacao.de(ev.tipo(), itens, d == null ? 0 : d.path("totalCentavos").asLong(0));
    if (inc.vazio() || d == null || !d.hasNonNull("eventoId")) {
      return true; // tipo que não entra no funil
    }
    UUID eventoId = ev.uuid("eventoId");
    Instant quando = ev.ocorridoEm() != null ? ev.ocorridoEm() : Instant.now();
    repo.somar(eventoId, Contabilizacao.minuto(quando), inc);
    if ("PagamentoConfirmado".equals(ev.tipo())) {
      for (JsonNode i : d.path("itens")) {
        if (i.hasNonNull("loteId")) {
          repo.somarVendaLote(
              eventoId,
              UUID.fromString(i.get("loteId").asText()),
              1,
              i.path("precoCentavos").asLong(0));
        }
      }
    }
    return true;
  }
}
