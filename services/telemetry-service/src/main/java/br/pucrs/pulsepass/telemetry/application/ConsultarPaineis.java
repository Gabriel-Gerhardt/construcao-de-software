package br.pucrs.pulsepass.telemetry.application;

import br.pucrs.pulsepass.telemetry.application.port.Portas.EventoTel;
import br.pucrs.pulsepass.telemetry.application.port.Portas.PontoMinuto;
import br.pucrs.pulsepass.telemetry.application.port.Portas.TelemetriaRepositorio;
import br.pucrs.pulsepass.telemetry.application.port.Portas.Totais;
import br.pucrs.pulsepass.telemetry.application.port.Portas.VendaLote;
import br.pucrs.pulsepass.telemetry.domain.Funil;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Painel de vendas do organizador (US34) e painel da plataforma (US35). */
@Service
public class ConsultarPaineis {

  /** Painel de um evento. */
  public record PainelEvento(
      EventoTel evento,
      Totais totais,
      FunilView funil,
      List<VendaLote> lotes,
      List<PontoMinuto> ultimaHora,
      Instant geradoEm) {}

  /** Resumo de evento para listas. */
  public record ResumoEvento(EventoTel evento, Totais totais, FunilView funil) {}

  /** Painel da plataforma. */
  public record PainelPlataforma(
      Totais totais,
      FunilView funil,
      long reservasEmAberto,
      long eventos,
      long organizadoresAprovados,
      long organizadoresBloqueados,
      List<ResumoEvento> topEventos,
      Instant geradoEm) {}

  /** Funil com taxas calculadas. */
  public record FunilView(
      long visualizacoes,
      long reservas,
      long pagos,
      double taxaReserva,
      double taxaPagamento,
      double conversao,
      double ocupacao) {}

  private final TelemetriaRepositorio repo;
  private final Clock clock;

  public ConsultarPaineis(TelemetriaRepositorio repo, Clock clock) {
    this.repo = repo;
    this.clock = clock;
  }

  /** Painel do evento; vazio se o evento não existe ou não é do organizador. */
  public Optional<PainelEvento> painelEvento(UUID eventoId, UUID organizadorId, boolean admin) {
    Optional<EventoTel> ev = repo.evento(eventoId);
    if (ev.isEmpty() || (!admin && !organizadorId.equals(ev.get().organizadorId()))) {
      return Optional.empty();
    }
    Instant agora = Instant.now(clock);
    Totais t = repo.totais(eventoId);
    return Optional.of(
        new PainelEvento(
            ev.get(),
            t,
            funil(t, ev.get().capacidade()),
            repo.vendasPorLote(eventoId),
            repo.serie(eventoId, agora.minus(Duration.ofHours(1))),
            agora));
  }

  public List<ResumoEvento> eventosDoOrganizador(UUID organizadorId) {
    return repo.eventosDoOrganizador(organizadorId).stream().map(this::resumo).toList();
  }

  public PainelPlataforma painelPlataforma() {
    Totais t = repo.totaisPlataforma();
    List<EventoTel> eventos = repo.eventos();
    long capacidade = eventos.stream().mapToLong(EventoTel::capacidade).sum();
    List<ResumoEvento> top =
        eventos.stream()
            .map(this::resumo)
            .sorted(
                (a, b) -> Long.compare(b.totais().receitaCentavos(), a.totais().receitaCentavos()))
            .limit(10)
            .toList();
    long emAberto = Math.max(0, t.reservas() - t.pagos() - t.expirados() - t.liberadas());
    return new PainelPlataforma(
        t,
        funil(t, capacidade),
        emAberto,
        eventos.size(),
        repo.organizadores("OrganizadorAprovado"),
        repo.organizadores("OrganizadorBloqueado"),
        top,
        Instant.now(clock));
  }

  private ResumoEvento resumo(EventoTel e) {
    Totais t = repo.totais(e.eventoId());
    return new ResumoEvento(e, t, funil(t, e.capacidade()));
  }

  static FunilView funil(Totais t, long capacidade) {
    Funil f = new Funil(t.visualizacoes(), t.reservas(), t.pagos(), t.ingressos(), capacidade);
    return new FunilView(
        t.visualizacoes(),
        t.reservas(),
        t.pagos(),
        f.taxaReserva(),
        f.taxaPagamento(),
        f.conversao(),
        f.ocupacao());
  }
}
