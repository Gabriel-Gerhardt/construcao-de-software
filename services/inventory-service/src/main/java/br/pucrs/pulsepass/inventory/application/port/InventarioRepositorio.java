package br.pucrs.pulsepass.inventory.application.port;

import br.pucrs.pulsepass.inventory.application.Visoes.AssentoSelecionado;
import br.pucrs.pulsepass.inventory.application.Visoes.AssentoView;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoDetalhe;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoResumo;
import br.pucrs.pulsepass.inventory.application.Visoes.NovoEvento;
import br.pucrs.pulsepass.inventory.application.Visoes.Operador;
import br.pucrs.pulsepass.inventory.application.Visoes.ReservaView;
import br.pucrs.pulsepass.inventory.domain.Evento;
import br.pucrs.pulsepass.inventory.domain.Lote;
import br.pucrs.pulsepass.inventory.domain.PoliticaReserva.EstadoReserva;
import br.pucrs.pulsepass.inventory.domain.Setor;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Porta de persistência do Inventário. As operações de reserva são {@code UPDATE}s condicionais: a
 * decisão de posse do assento acontece no PostgreSQL (ADR-002), nunca em memória.
 */
public interface InventarioRepositorio {

  // ---- Eventos, setores e lotes

  void inserirEvento(UUID id, UUID organizadorId, NovoEvento dados);

  Optional<Evento> carregarEvento(UUID id);

  Optional<EventoDetalhe> detalhe(UUID id, Instant agora);

  void atualizarEstado(Evento evento);

  List<EventoResumo> eventosDoOrganizador(UUID organizadorId, Instant agora);

  List<EventoResumo> catalogo(String termo, String cidade, Instant agora);

  void inserirSetor(Setor setor, List<Setor.Lugar> lugares);

  Optional<Setor> setor(UUID setorId);

  void inserirLote(Lote lote, UUID eventoId);

  Optional<Lote> lote(UUID loteId);

  void encerrarLote(UUID loteId);

  int contarSetores(UUID eventoId);

  int contarLotes(UUID eventoId);

  List<AssentoView> assentos(UUID setorId);

  void substituirOperadores(UUID eventoId, List<Operador> operadores);

  // ---- Reservas

  Optional<ReservaView> reserva(UUID reservaId);

  Optional<ReservaView> reservaPorPedido(UUID pedidoId);

  List<AssentoSelecionado> assentosDoEvento(UUID eventoId, Collection<UUID> ids);

  /** Lote ativo (mais barato) de cada setor no instante informado. */
  Map<UUID, Lote> lotesAtivos(Collection<UUID> setores, Instant agora);

  /**
   * Bloqueia os assentos em ordem de id ({@code SELECT ... ORDER BY id FOR UPDATE}) e os marca
   * RESERVADO somente se ainda estiverem DISPONIVEL.
   *
   * @return quantidade de linhas afetadas (deve ser igual à de assentos pedidos)
   */
  int bloquearAssentos(List<UUID> idsOrdenados, UUID reservaId);

  /** {@code reservados + vendidos + n <= quantidade}, na mesma transação. */
  boolean reservarNoLote(UUID loteId, int n);

  /** Insere a reserva com {@code expira_em = now() + 10 min} pelo relógio do banco. */
  ReservaView inserirReserva(
      UUID id, UUID pedidoId, UUID compradorId, UUID eventoId, List<NovoItem> itens);

  /** Confirma só se {@code ATIVA AND now() < expira_em} (invariante I3). */
  boolean confirmar(UUID reservaId, UUID pedidoId);

  void venderAssentos(UUID reservaId);

  /** Finaliza uma reserva ATIVA. Se {@code somenteVencida}, exige {@code expira_em <= now()}. */
  boolean finalizarAtiva(UUID reservaId, EstadoReserva novo, boolean somenteVencida);

  void devolverAssentos(UUID reservaId);

  /** Ajusta contadores do lote: reservados → vendidos (venda) ou reservados → 0 (devolução). */
  void ajustarLotes(UUID reservaId, boolean venda);

  /** Reservas ATIVA vencidas, bloqueadas com {@code FOR UPDATE SKIP LOCKED}. */
  List<UUID> travarReservasVencidas(int limite);

  /** Item a inserir na reserva. */
  record NovoItem(UUID assentoId, UUID loteId, long precoCentavos, String descricao) {}
}
