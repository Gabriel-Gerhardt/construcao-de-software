package br.pucrs.pulsepass.inventory.application;

import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.commons.outbox.OutboxWriter;
import br.pucrs.pulsepass.commons.web.ApiException;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoDetalhe;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoResumo;
import br.pucrs.pulsepass.inventory.application.Visoes.NovoEvento;
import br.pucrs.pulsepass.inventory.application.Visoes.Operador;
import br.pucrs.pulsepass.inventory.application.port.CatalogoCache;
import br.pucrs.pulsepass.inventory.application.port.InventarioRepositorio;
import br.pucrs.pulsepass.inventory.domain.Evento;
import br.pucrs.pulsepass.inventory.domain.Lote;
import br.pucrs.pulsepass.inventory.domain.Setor;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Caso de uso do organizador: eventos, mapa, lotes, publicação e operadores (EP3). */
@Service
public class GerenciarEvento {

  private final InventarioRepositorio repo;
  private final OutboxWriter outbox;
  private final CatalogoCache cache;
  private final Clock clock;

  public GerenciarEvento(
      InventarioRepositorio repo, OutboxWriter outbox, CatalogoCache cache, Clock clock) {
    this.repo = repo;
    this.outbox = outbox;
    this.cache = cache;
    this.clock = clock;
  }

  @Transactional
  public UUID criar(UUID organizadorId, NovoEvento dados) {
    if (dados.cidade() == null || dados.cidade().isBlank()) {
      throw new IllegalArgumentException("cidade é obrigatória");
    }
    UUID id = UuidV7.gerar(clock);
    Evento.novo(id, organizadorId, dados.nome(), dados.inicio(), Instant.now(clock));
    repo.inserirEvento(id, organizadorId, dados);
    return id;
  }

  @Transactional(readOnly = true)
  public List<EventoResumo> meusEventos(UUID organizadorId) {
    return repo.eventosDoOrganizador(organizadorId, Instant.now(clock));
  }

  @Transactional(readOnly = true)
  public EventoDetalhe detalheDoDono(UUID eventoId, UUID organizadorId) {
    exigirDono(eventoId, organizadorId);
    return repo.detalhe(eventoId, Instant.now(clock)).orElseThrow();
  }

  @Transactional
  public UUID adicionarSetor(
      UUID eventoId,
      UUID organizadorId,
      String nome,
      Setor.Tipo tipo,
      int fileiras,
      int assentosPorFileira,
      int capacidade) {
    Evento e = exigirDono(eventoId, organizadorId);
    e.exigirEditavel();
    Setor setor =
        new Setor(
            UuidV7.gerar(clock), eventoId, nome, tipo, fileiras, assentosPorFileira, capacidade);
    repo.inserirSetor(setor, setor.gerarLugares(() -> UuidV7.gerar(clock)));
    return setor.id();
  }

  @Transactional
  public UUID adicionarLote(
      UUID eventoId,
      UUID organizadorId,
      UUID setorId,
      String nome,
      long precoCentavos,
      int quantidade,
      Instant vendeDe,
      Instant vendeAte) {
    Evento e = exigirDono(eventoId, organizadorId);
    Setor setor =
        repo.setor(setorId)
            .filter(s -> s.eventoId().equals(eventoId))
            .orElseThrow(() -> ApiException.naoEncontrado("Setor"));
    if (quantidade > setor.capacidade()) {
      throw new IllegalArgumentException("quantidade do lote maior que a capacidade do setor");
    }
    Lote lote =
        Lote.novo(
            UuidV7.gerar(clock),
            setorId,
            nome,
            precoCentavos,
            quantidade,
            vendeDe,
            vendeAte,
            e.inicio());
    repo.inserirLote(lote, eventoId);
    invalidarCatalogo();
    return lote.id();
  }

  /** Encerra o lote: novas reservas bloqueadas; reservas ativas ainda podem ser pagas (US13). */
  @Transactional
  public void encerrarLote(UUID eventoId, UUID organizadorId, UUID loteId) {
    exigirDono(eventoId, organizadorId);
    repo.lote(loteId).orElseThrow(() -> ApiException.naoEncontrado("Lote"));
    repo.encerrarLote(loteId);
    invalidarCatalogo();
  }

  @Transactional
  public void publicar(UUID eventoId, UUID organizadorId) {
    Evento e = exigirDono(eventoId, organizadorId);
    e.publicar(repo.contarSetores(eventoId), repo.contarLotes(eventoId));
    repo.atualizarEstado(e);
    EventoDetalhe d = repo.detalhe(eventoId, Instant.now(clock)).orElseThrow();
    outbox.gravar(EventosInventario.eventoPublicado("EventoPublicado", d));
    invalidarCatalogo();
  }

  @Transactional
  public void encerrar(UUID eventoId, UUID organizadorId) {
    Evento e = exigirDono(eventoId, organizadorId);
    e.encerrar();
    repo.atualizarEstado(e);
    EventoDetalhe d = repo.detalhe(eventoId, Instant.now(clock)).orElseThrow();
    outbox.gravar(EventosInventario.eventoPublicado("EventoEncerrado", d));
    invalidarCatalogo();
  }

  /** Vincula operadores ao evento (US07/US29); o Ticket Service recebe a projeção por evento. */
  @Transactional
  public void atribuirOperadores(UUID eventoId, UUID organizadorId, List<Operador> operadores) {
    Evento e = exigirDono(eventoId, organizadorId);
    repo.substituirOperadores(eventoId, operadores);
    outbox.gravar(EventosInventario.operadores(eventoId, organizadorId, e.nome(), operadores));
  }

  private Evento exigirDono(UUID eventoId, UUID organizadorId) {
    Evento e =
        repo.carregarEvento(eventoId).orElseThrow(() -> ApiException.naoEncontrado("Evento"));
    if (!e.pertenceA(organizadorId)) {
      // RNF20: organizador só acessa os próprios eventos
      throw ApiException.proibido("Evento pertence a outro organizador");
    }
    return e;
  }

  private void invalidarCatalogo() {
    Transacoes.aposCommit(() -> cache.invalidarPrefixo(ConsultarCatalogo.PREFIXO_CATALOGO));
  }
}
