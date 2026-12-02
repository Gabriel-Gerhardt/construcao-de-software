package br.pucrs.pulsepass.inventory.application;

import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.commons.outbox.OutboxWriter;
import br.pucrs.pulsepass.commons.web.ApiException;
import br.pucrs.pulsepass.inventory.application.Visoes.AssentoSelecionado;
import br.pucrs.pulsepass.inventory.application.Visoes.ReservaView;
import br.pucrs.pulsepass.inventory.application.port.CatalogoCache;
import br.pucrs.pulsepass.inventory.application.port.InventarioRepositorio;
import br.pucrs.pulsepass.inventory.application.port.InventarioRepositorio.NovoItem;
import br.pucrs.pulsepass.inventory.domain.Evento;
import br.pucrs.pulsepass.inventory.domain.Lote;
import br.pucrs.pulsepass.inventory.domain.PoliticaReserva;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reserva atômica de 1 a 6 assentos, tudo ou nada (US18, RNF01, RNF02, ADR-002).
 *
 * <p>Os "locks concorrentes" exigidos pelo enunciado são os bloqueios de linha obtidos pelo {@code
 * SELECT ... ORDER BY id FOR UPDATE} + {@code UPDATE ... WHERE estado='DISPONIVEL'}: se o número de
 * linhas afetadas for menor que o de assentos pedidos, a transação inteira é desfeita. Idempotente
 * por {@code pedidoId}.
 */
@Service
public class ReservarAssentos {

  private final InventarioRepositorio repo;
  private final OutboxWriter outbox;
  private final CatalogoCache cache;
  private final Clock clock;
  private final MeterRegistry metricas;

  public ReservarAssentos(
      InventarioRepositorio repo,
      OutboxWriter outbox,
      CatalogoCache cache,
      Clock clock,
      MeterRegistry metricas) {
    this.repo = repo;
    this.outbox = outbox;
    this.cache = cache;
    this.clock = clock;
    this.metricas = metricas;
  }

  /** Comando de reserva vindo do Checkout. */
  public record Comando(UUID pedidoId, UUID compradorId, UUID eventoId, List<UUID> assentos) {}

  @Transactional
  public ReservaView executar(Comando cmd) {
    Optional<ReservaView> existente = repo.reservaPorPedido(cmd.pedidoId());
    if (existente.isPresent()) {
      return existente.get(); // repetição do mesmo pedido: mesma resposta
    }
    List<UUID> ordenados = PoliticaReserva.validarSelecao(cmd.assentos());
    Evento evento =
        repo.carregarEvento(cmd.eventoId()).orElseThrow(() -> ApiException.naoEncontrado("Evento"));
    if (!evento.aceitaReservas()) {
      throw ApiException.conflito("EVENTO_FECHADO", "Evento não está com vendas abertas");
    }
    List<AssentoSelecionado> selecionados = repo.assentosDoEvento(cmd.eventoId(), ordenados);
    if (selecionados.size() != ordenados.size()) {
      throw ApiException.naoEncontrado("Assento");
    }

    Instant agora = Instant.now(clock);
    Collection<UUID> setores =
        selecionados.stream().map(AssentoSelecionado::setorId).collect(Collectors.toSet());
    Map<UUID, Lote> lotes = repo.lotesAtivos(setores, agora);
    for (UUID setor : setores) {
      if (!lotes.containsKey(setor)) {
        throw ApiException.conflito(
            "LOTE_INDISPONIVEL", "Não há lote à venda para um dos setores escolhidos");
      }
    }

    UUID reservaId = UuidV7.gerar(clock);
    int afetados = repo.bloquearAssentos(ordenados, reservaId);
    if (afetados != ordenados.size()) {
      metricas.counter("reservas_conflito_total").increment();
      // Exceção de runtime → rollback: nenhum assento fica bloqueado (tudo ou nada).
      throw ApiException.conflito("ASSENTO_INDISPONIVEL", "Assento indisponível, escolha outro");
    }

    Map<UUID, Integer> porLote = new LinkedHashMap<>();
    List<NovoItem> itens = new ArrayList<>();
    for (AssentoSelecionado a : selecionados) {
      Lote lote = lotes.get(a.setorId());
      porLote.merge(lote.id(), 1, Integer::sum);
      itens.add(
          new NovoItem(a.id(), lote.id(), lote.precoCentavos(), a.setorNome() + " " + a.rotulo()));
    }
    for (Map.Entry<UUID, Integer> e : porLote.entrySet()) {
      if (!repo.reservarNoLote(e.getKey(), e.getValue())) {
        throw ApiException.conflito("LOTE_ESGOTADO", "Lote esgotado para este setor");
      }
    }

    ReservaView reserva =
        repo.inserirReserva(reservaId, cmd.pedidoId(), cmd.compradorId(), cmd.eventoId(), itens);
    outbox.gravar(EventosInventario.reserva("ReservaCriada", reserva, null));
    metricas.counter("reservas_criadas_total").increment();
    invalidarMapas(new HashSet<>(setores));
    return reserva;
  }

  private void invalidarMapas(Collection<UUID> setores) {
    Transacoes.aposCommit(
        () -> setores.forEach(s -> cache.invalidar(ConsultarCatalogo.PREFIXO_MAPA + s)));
  }
}
