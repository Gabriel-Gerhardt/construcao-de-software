package br.pucrs.pulsepass.payment.domain;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Regras do simulador. Idempotente pela chave {@code pagamentoId}: autorizar duas vezes o mesmo
 * pagamento devolve a mesma autorização, sem nova cobrança.
 *
 * <p>Modos de teste pelo final do número do cartão simulado: {@code 0002} recusa; qualquer outro
 * aprova. O modo global {@link Modo} permite simular indisponibilidade e atraso.
 */
public class Gateway {

  /** Modo global de operação, alterado em tempo de execução para demonstrar resiliência. */
  public enum Modo {
    NORMAL,
    RECUSAR_TUDO,
    INDISPONIVEL,
    LENTO
  }

  /** Estados da autorização. */
  public enum Estado {
    AUTORIZADO,
    RECUSADO,
    CAPTURADO,
    CANCELADO
  }

  /** Autorização registrada. */
  public record Autorizacao(
      UUID pagamentoId, long valorCentavos, Estado estado, String referencia) {}

  private final Map<UUID, Autorizacao> autorizacoes = new ConcurrentHashMap<>();
  private volatile Modo modo = Modo.NORMAL;

  public Modo modo() {
    return modo;
  }

  public void alterarModo(Modo novo) {
    this.modo = novo;
  }

  public Autorizacao autorizar(UUID pagamentoId, long valorCentavos, String cartaoFinal) {
    if (valorCentavos <= 0) {
      throw new IllegalArgumentException("valor deve ser positivo");
    }
    return autorizacoes.computeIfAbsent(
        pagamentoId,
        id -> {
          boolean recusa = modo == Modo.RECUSAR_TUDO || "0002".equals(cartaoFinal);
          return new Autorizacao(
              id,
              valorCentavos,
              recusa ? Estado.RECUSADO : Estado.AUTORIZADO,
              "SIM-" + id.toString().substring(0, 8).toUpperCase());
        });
  }

  public Autorizacao capturar(UUID pagamentoId) {
    return autorizacoes.compute(
        pagamentoId,
        (id, atual) -> {
          if (atual == null) {
            throw new IllegalStateException("Autorização inexistente");
          }
          return switch (atual.estado()) {
            case AUTORIZADO, CAPTURADO -> comEstado(atual, Estado.CAPTURADO);
            default -> throw new IllegalStateException("Não é possível capturar " + atual.estado());
          };
        });
  }

  public Autorizacao cancelar(UUID pagamentoId) {
    return autorizacoes.compute(
        pagamentoId,
        (id, atual) -> {
          if (atual == null) {
            throw new IllegalStateException("Autorização inexistente");
          }
          return switch (atual.estado()) {
            case AUTORIZADO, CANCELADO, CAPTURADO -> comEstado(atual, Estado.CANCELADO);
            default -> atual;
          };
        });
  }

  public Autorizacao consultar(UUID pagamentoId) {
    return autorizacoes.get(pagamentoId);
  }

  private static Autorizacao comEstado(Autorizacao a, Estado e) {
    return new Autorizacao(a.pagamentoId(), a.valorCentavos(), e, a.referencia());
  }
}
