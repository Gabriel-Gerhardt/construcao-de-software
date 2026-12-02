package br.pucrs.pulsepass.telemetry.application.port;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.telemetry.domain.Contabilizacao.Incremento;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Portas de saída do Telemetry Service. */
public final class Portas {

  private Portas() {}

  /** Evento do catálogo projetado. */
  public record EventoTel(
      UUID eventoId,
      UUID organizadorId,
      String nome,
      Instant inicio,
      int capacidade,
      String estado) {}

  /** Totais de um evento. */
  public record Totais(
      long visualizacoes,
      long checkouts,
      long reservas,
      long pagos,
      long ingressos,
      long expirados,
      long liberadas,
      long checkins,
      long receitaCentavos) {}

  /** Ponto da série por minuto. */
  public record PontoMinuto(
      Instant minuto, long visualizacoes, long reservas, long pagos, long receitaCentavos) {}

  /** Vendas por lote. */
  public record VendaLote(
      UUID loteId, String nome, int quantidade, long vendidos, long receitaCentavos) {}

  /** Publicação direta da navegação no Kafka (documento 3, seção 3.2.1: sem Outbox). */
  public interface PublicadorNavegacao {
    void publicar(List<DomainEvent> eventos);
  }

  /** Persistência dos agregados. */
  public interface TelemetriaRepositorio {

    void salvarEvento(EventoTel e);

    void salvarLote(UUID loteId, UUID eventoId, String nome, int quantidade);

    Optional<EventoTel> evento(UUID eventoId);

    List<EventoTel> eventosDoOrganizador(UUID organizadorId);

    List<EventoTel> eventos();

    void somar(UUID eventoId, Instant minuto, Incremento inc);

    void somarVendaLote(UUID eventoId, UUID loteId, int vendidos, long receitaCentavos);

    void contarOrganizador(String tipo);

    Totais totais(UUID eventoId);

    Totais totaisPlataforma();

    List<PontoMinuto> serie(UUID eventoId, Instant desde);

    List<VendaLote> vendasPorLote(UUID eventoId);

    long organizadores(String tipo);
  }
}
