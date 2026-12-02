package br.pucrs.pulsepass.checkout.application;

import br.pucrs.pulsepass.checkout.application.port.Portas.Comprador;
import br.pucrs.pulsepass.checkout.application.port.Portas.PedidoRepositorio;
import br.pucrs.pulsepass.checkout.domain.Pedido;
import br.pucrs.pulsepass.checkout.domain.TransicaoInvalidaException;
import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.outbox.OutboxWriter;
import br.pucrs.pulsepass.commons.web.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Aplica uma transição da FSM em uma transação ACID junto com os eventos da Outbox (RNF06). O
 * {@code UPDATE} é condicional à versão: transições concorrentes (ex.: expiração × pagamento) não
 * se sobrepõem.
 */
@Component
public class TransicoesPedido {

  private static final Logger LOG = LoggerFactory.getLogger(TransicoesPedido.class);

  private final PedidoRepositorio repo;
  private final OutboxWriter outbox;
  private final TransactionTemplate tx;
  private final MeterRegistry metricas;
  private final Clock clock;

  public TransicoesPedido(
      PedidoRepositorio repo,
      OutboxWriter outbox,
      PlatformTransactionManager txm,
      MeterRegistry metricas,
      Clock clock) {
    this.repo = repo;
    this.outbox = outbox;
    this.tx = new TransactionTemplate(txm);
    this.metricas = metricas;
    this.clock = clock;
  }

  /** Executa {@code acao} dentro de uma transação. */
  public <T> T emTransacao(java.util.function.Supplier<T> acao) {
    return tx.execute(s -> acao.get());
  }

  /**
   * Carrega o pedido, aplica a mutação (que devolve os eventos a publicar) e persiste tudo na mesma
   * transação.
   */
  public Pedido aplicar(UUID pedidoId, Function<Pedido, List<DomainEvent>> mutacao) {
    try {
      return tx.execute(
          s -> {
            Pedido p =
                repo.buscar(pedidoId).orElseThrow(() -> ApiException.naoEncontrado("Pedido"));
            long antes = p.versao();
            List<DomainEvent> eventos = mutacao.apply(p);
            if (p.versao() != antes && !repo.atualizar(p, antes)) {
              throw ApiException.conflito("CONCORRENCIA", "Pedido alterado por outra operação");
            }
            eventos.forEach(outbox::gravar);
            return p;
          });
    } catch (TransicaoInvalidaException e) {
      metricas
          .counter("fsm_transicao_invalida_total", "de", e.de().name(), "para", e.para().name())
          .increment();
      LOG.info("Transição rejeitada no pedido {}: {}", pedidoId, e.getMessage());
      throw e;
    }
  }

  /** Monta um evento de {@code checkout.pedidos.v1} com os dados comuns do pedido. */
  public DomainEvent evento(String tipo, Pedido p, Map<String, Object> extras) {
    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("pedidoId", p.id().toString());
    dados.put("compradorId", p.compradorId().toString());
    dados.put("eventoId", p.eventoId().toString());
    dados.put("estado", p.estado().name());
    dados.put("totalCentavos", p.totalCentavos());
    if (p.reservaId() != null) {
      dados.put("reservaId", p.reservaId().toString());
    }
    if (p.expiraEm() != null) {
      dados.put("expiraEm", p.expiraEm().toString());
    }
    if (p.motivo() != null) {
      dados.put("motivo", p.motivo().name());
    }
    dados.put("quantidade", p.itens().size());
    if (extras != null) {
      dados.putAll(extras);
    }
    return new DomainEvent(
        Topicos.CHECKOUT_PEDIDOS, p.id().toString(), tipo, p.id(), p.versao(), p.id(), dados);
  }

  /** Evento {@code PagamentoConfirmado}: tudo o que o Ticket Service precisa para emitir. */
  public DomainEvent pagamentoConfirmado(Pedido p, Comprador c) {
    Map<String, Object> extras = new LinkedHashMap<>();
    extras.put("titularNome", c == null || c.nome() == null ? "" : c.nome());
    extras.put("titularEmail", c == null || c.email() == null ? "" : c.email());
    extras.put("pagoEm", Instant.now(clock).toString());
    extras.put(
        "itens",
        p.itens().stream()
            .map(
                i ->
                    Map.of(
                        "itemPedidoId", i.id().toString(),
                        "assentoId", i.assentoId().toString(),
                        "loteId", i.loteId().toString(),
                        "descricao", i.descricao(),
                        "precoCentavos", i.precoCentavos()))
            .toList());
    return evento("PagamentoConfirmado", p, extras);
  }

  public Instant agora() {
    return Instant.now(clock);
  }
}
