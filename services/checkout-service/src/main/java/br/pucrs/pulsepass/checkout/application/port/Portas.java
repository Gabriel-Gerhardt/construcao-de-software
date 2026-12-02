package br.pucrs.pulsepass.checkout.application.port;

import br.pucrs.pulsepass.checkout.domain.Pagamento;
import br.pucrs.pulsepass.checkout.domain.Pedido;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.Registro;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Portas de saída do Checkout. */
public final class Portas {

  private Portas() {}

  /** Dados do comprador gravados no pedido (nome e e-mail para o ingresso). */
  public record Comprador(UUID id, String nome, String email) {}

  /** Persistência de pedidos e pagamentos. */
  public interface PedidoRepositorio {

    void inserir(Pedido p, Comprador comprador, String chaveIdempotencia);

    Optional<Pedido> buscar(UUID id);

    Optional<Pedido> buscarPorChave(UUID compradorId, String chave);

    Optional<Comprador> comprador(UUID pedidoId);

    List<Pedido> doComprador(UUID compradorId);

    /**
     * {@code UPDATE ... WHERE id = :id AND versao = :versaoAnterior}: se outra transação mudou o
     * pedido antes, nenhuma linha é afetada e a transição não acontece.
     */
    boolean atualizar(Pedido p, long versaoAnterior);

    /** Pedidos AGUARDANDO parados há mais que o limite (reconciliação). */
    List<UUID> aguardandoParados(Instant limite, int max);

    void inserirPagamento(Pagamento p);

    /**
     * {@code UPDATE pagamento SET estado = :para WHERE id = :id AND estado = :de}.
     *
     * @return {@code false} se outra operação mudou o pagamento antes (ex.: expiração)
     */
    boolean mudarPagamento(UUID id, Pagamento.Estado de, Pagamento.Estado para, String referencia);

    /** Pagamento em curso (AUTORIZANDO/AUTORIZADO) ou capturado do pedido, se houver. */
    Optional<Pagamento> pagamentoAtivo(UUID pedidoId);

    Optional<Pagamento> ultimoPagamento(UUID pedidoId);
  }

  /** Persistência dos registros de Idempotency-Key. */
  public interface IdempotenciaRepositorio {

    /** Insere EM_ANDAMENTO; devolve {@code false} se já existia registro para a chave. */
    boolean reservarChave(UUID usuario, String escopo, String chave, String hash, Instant expira);

    Optional<Registro> buscar(UUID usuario, String escopo, String chave);

    Optional<RespostaGuardada> resposta(UUID usuario, String escopo, String chave);

    void concluir(UUID usuario, String escopo, String chave, int status, String corpo);

    void remover(UUID usuario, String escopo, String chave);

    int limparExpirados();
  }

  /** Resposta HTTP guardada para replay. */
  public record RespostaGuardada(int status, String corpo) {}

  /** Cliente do Inventário (síncrono, interno, com Resilience4j). */
  public interface Inventario {

    /** Item reservado. */
    record ItemReservado(UUID assentoId, UUID loteId, long precoCentavos, String descricao) {}

    /** Reserva criada. */
    record Reserva(UUID id, Instant expiraEm, List<ItemReservado> itens) {}

    Reserva reservar(UUID pedidoId, UUID compradorId, UUID eventoId, List<UUID> assentos);

    void confirmar(UUID reservaId, UUID pedidoId);

    void liberar(UUID reservaId, UUID pedidoId, String motivo);
  }

  /** Gateway financeiro (simulador externo). */
  public interface GatewayPagamento {

    /** Resultado da autorização. */
    enum Resultado {
      AUTORIZADO,
      RECUSADO,
      CAPTURADO,
      CANCELADO,
      DESCONHECIDO
    }

    /** Resposta do gateway. */
    record Resposta(Resultado resultado, String referencia) {}

    Resposta autorizar(UUID pagamentoId, long valorCentavos, String cartaoFinal);

    Resposta capturar(UUID pagamentoId);

    Resposta cancelar(UUID pagamentoId);

    Resposta consultar(UUID pagamentoId);
  }

  /** Falha de negócio devolvida por um sistema vizinho (4xx), com código estável. */
  public static class RecusaNegocioException extends RuntimeException {
    private final int status;
    private final String codigo;

    public RecusaNegocioException(int status, String codigo, String mensagem) {
      super(mensagem);
      this.status = status;
      this.codigo = codigo;
    }

    public int status() {
      return status;
    }

    public String codigo() {
      return codigo;
    }
  }

  /** Sistema vizinho indisponível (timeout, 5xx, circuito aberto): tentar de novo depois. */
  public static class IndisponivelException extends RuntimeException {
    public IndisponivelException(String mensagem, Throwable causa) {
      super(mensagem, causa);
    }
  }
}
