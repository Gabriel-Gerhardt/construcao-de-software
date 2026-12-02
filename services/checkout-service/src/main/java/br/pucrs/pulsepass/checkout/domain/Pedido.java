package br.pucrs.pulsepass.checkout.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Pedido e sua máquina de estados finitos [Enunciado]: Criado, Reservado, Aguardando, Pago,
 * Expirado (documento 2, seção 2.4). Domínio puro (RNF34). Nenhum estado novo foi criado:
 * cancelamento, falha de reserva e pagamento tardio são <b>motivos</b> de Expirado.
 *
 * <p>Transições válidas:
 *
 * <pre>
 * Criado     → Reservado  (Inventário reservou)       | Criado     → Expirado (FALHA_RESERVA)
 * Reservado  → Aguardando (pagamento iniciado no prazo)| Reservado  → Expirado (TIMEOUT, CANCELADO_USUARIO)
 * Aguardando → Pago       (autorizado+confirmado+capturado)
 * Aguardando → Reservado  (recusado, ainda no prazo)   | Aguardando → Expirado (TIMEOUT, PAGAMENTO_TARDIO)
 * Pago, Expirado: estados finais — qualquer evento é rejeitado (RNF04, invariante I7)
 * </pre>
 */
public final class Pedido {

  /** Estados da FSM. */
  public enum Estado {
    CRIADO,
    RESERVADO,
    AGUARDANDO,
    PAGO,
    EXPIRADO;

    public boolean finalizado() {
      return this == PAGO || this == EXPIRADO;
    }
  }

  /** Motivos de expiração. */
  public enum Motivo {
    TIMEOUT,
    CANCELADO_USUARIO,
    FALHA_RESERVA,
    PAGAMENTO_TARDIO
  }

  /** Item do pedido (um por assento). */
  public record Item(UUID id, UUID assentoId, UUID loteId, long precoCentavos, String descricao) {}

  /** Limite de itens por pedido (US18). */
  public static final int MAXIMO_ITENS = 6;

  private final UUID id;
  private final UUID compradorId;
  private final UUID eventoId;
  private UUID reservaId;
  private Estado estado;
  private Motivo motivo;
  private long totalCentavos;
  private Instant expiraEm;
  private long versao;
  private List<Item> itens;

  public Pedido(
      UUID id,
      UUID compradorId,
      UUID eventoId,
      UUID reservaId,
      Estado estado,
      Motivo motivo,
      long totalCentavos,
      Instant expiraEm,
      long versao,
      List<Item> itens) {
    if (id == null || compradorId == null || eventoId == null || estado == null) {
      throw new IllegalArgumentException("id, comprador, evento e estado são obrigatórios");
    }
    this.id = id;
    this.compradorId = compradorId;
    this.eventoId = eventoId;
    this.reservaId = reservaId;
    this.estado = estado;
    this.motivo = motivo;
    this.totalCentavos = totalCentavos;
    this.expiraEm = expiraEm;
    this.versao = versao;
    this.itens = itens == null ? List.of() : List.copyOf(itens);
  }

  /** Novo pedido sempre começa em Criado (POST /pedidos). */
  public static Pedido criar(UUID id, UUID compradorId, UUID eventoId, int quantidadeAssentos) {
    if (quantidadeAssentos < 1 || quantidadeAssentos > MAXIMO_ITENS) {
      throw new IllegalArgumentException("Um pedido tem de 1 a " + MAXIMO_ITENS + " assentos");
    }
    return new Pedido(id, compradorId, eventoId, null, Estado.CRIADO, null, 0, null, 0, List.of());
  }

  // ----------------------------------------------------------------- transições

  /** Criado → Reservado: o Inventário bloqueou todos os assentos. */
  public void reservar(UUID reservaId, Instant expiraEm, List<Item> itens) {
    exigir(Estado.CRIADO, Estado.RESERVADO);
    if (reservaId == null || expiraEm == null || itens == null || itens.isEmpty()) {
      throw new IllegalArgumentException("reserva, prazo e itens são obrigatórios");
    }
    this.reservaId = reservaId;
    this.expiraEm = expiraEm;
    this.itens = List.copyOf(itens);
    this.totalCentavos = itens.stream().mapToLong(Item::precoCentavos).sum();
    mudar(Estado.RESERVADO, null);
  }

  /** Reservado → Aguardando: só dentro do prazo da reserva (checagem local). */
  public void iniciarPagamento(Instant agora) {
    exigir(Estado.RESERVADO, Estado.AGUARDANDO);
    if (!agora.isBefore(expiraEm)) {
      throw new PrazoEsgotadoException();
    }
    mudar(Estado.AGUARDANDO, null);
  }

  /** Aguardando → Pago: autorizado, reserva confirmada no Inventário e capturado. */
  public void confirmarPagamento() {
    exigir(Estado.AGUARDANDO, Estado.PAGO);
    mudar(Estado.PAGO, null);
  }

  /**
   * Aguardando → Reservado: gateway recusou e a reserva ainda vale; mantém o prazo original (US24).
   * Fora do prazo, vai para Expirado (TIMEOUT).
   */
  public void registrarRecusa(Instant agora) {
    exigir(Estado.AGUARDANDO, Estado.RESERVADO);
    if (agora.isBefore(expiraEm)) {
      mudar(Estado.RESERVADO, null);
    } else {
      mudar(Estado.EXPIRADO, Motivo.TIMEOUT);
    }
  }

  /** Expira o pedido pelo motivo informado, validando de qual estado ele pode vir. */
  public void expirar(Motivo motivo) {
    if (motivo == null) {
      throw new IllegalArgumentException("motivo é obrigatório");
    }
    exigirNaoFinal(Estado.EXPIRADO);
    boolean valido =
        switch (motivo) {
          case FALHA_RESERVA -> estado == Estado.CRIADO;
          case CANCELADO_USUARIO -> estado == Estado.RESERVADO || estado == Estado.CRIADO;
          case TIMEOUT ->
              estado == Estado.RESERVADO || estado == Estado.AGUARDANDO || estado == Estado.CRIADO;
          case PAGAMENTO_TARDIO -> estado == Estado.AGUARDANDO;
        };
    if (!valido) {
      throw new TransicaoInvalidaException(estado, Estado.EXPIRADO);
    }
    mudar(Estado.EXPIRADO, motivo);
  }

  /** O comprador do pedido é o dono do recurso (invariante I4). */
  public boolean pertenceA(UUID usuarioId) {
    return compradorId.equals(usuarioId);
  }

  public boolean dentroDoPrazo(Instant agora) {
    return expiraEm != null && agora.isBefore(expiraEm);
  }

  private void exigir(Estado esperado, Estado destino) {
    exigirNaoFinal(destino);
    if (estado != esperado) {
      throw new TransicaoInvalidaException(estado, destino);
    }
  }

  private void exigirNaoFinal(Estado destino) {
    if (estado.finalizado()) {
      throw new TransicaoInvalidaException(estado, destino);
    }
  }

  private void mudar(Estado novo, Motivo m) {
    this.estado = novo;
    this.motivo = m;
    this.versao++;
  }

  // ----------------------------------------------------------------- leitura

  public UUID id() {
    return id;
  }

  public UUID compradorId() {
    return compradorId;
  }

  public UUID eventoId() {
    return eventoId;
  }

  public UUID reservaId() {
    return reservaId;
  }

  public Estado estado() {
    return estado;
  }

  public Motivo motivo() {
    return motivo;
  }

  public long totalCentavos() {
    return totalCentavos;
  }

  public Instant expiraEm() {
    return expiraEm;
  }

  public long versao() {
    return versao;
  }

  public List<Item> itens() {
    return itens;
  }
}
