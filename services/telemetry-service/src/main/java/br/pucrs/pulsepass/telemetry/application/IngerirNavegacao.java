package br.pucrs.pulsepass.telemetry.application;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.telemetry.application.port.Portas.PublicadorNavegacao;
import br.pucrs.pulsepass.telemetry.domain.LoteNavegacao;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Ingestão pública dos eventos de navegação da SPA (US36). Não guarda dado pessoal: só a sessão
 * anônima gerada no navegador. O horário é o do servidor (não se confia no relógio do cliente).
 */
@Service
public class IngerirNavegacao {

  /** Item do lote. */
  public record Item(String tipo, UUID eventoId) {}

  private final PublicadorNavegacao publicador;
  private final Clock clock;
  private final MeterRegistry metricas;

  public IngerirNavegacao(PublicadorNavegacao publicador, Clock clock, MeterRegistry metricas) {
    this.publicador = publicador;
    this.clock = clock;
    this.metricas = metricas;
  }

  public int ingerir(UUID sessaoAnonima, String origem, List<Item> itens) {
    LoteNavegacao.validar(itens == null ? null : itens.stream().map(Item::tipo).toList());
    if (sessaoAnonima == null || itens.stream().anyMatch(i -> i.eventoId() == null)) {
      throw new IllegalArgumentException("sessaoAnonima e eventoId são obrigatórios");
    }
    Instant agora = Instant.now(clock);
    List<DomainEvent> eventos =
        itens.stream()
            .map(
                i -> {
                  Map<String, Object> dados = new LinkedHashMap<>();
                  dados.put("eventoId", i.eventoId().toString());
                  dados.put("sessaoAnonima", sessaoAnonima.toString());
                  dados.put("origem", origem == null || origem.isBlank() ? "spa" : origem);
                  dados.put("visualizadoEm", agora.toString());
                  return new DomainEvent(
                      Topicos.TELEMETRIA_NAVEGACAO,
                      i.eventoId().toString(),
                      i.tipo(),
                      i.eventoId(),
                      0,
                      i.eventoId(),
                      dados);
                })
            .toList();
    publicador.publicar(eventos);
    metricas.counter("telemetria_navegacao_recebidos_total").increment(eventos.size());
    return eventos.size();
  }
}
