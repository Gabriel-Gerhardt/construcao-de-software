package br.pucrs.pulsepass.realtime.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Traduz eventos de domínio em mensagens de tela (US20, US28) e decide quem pode assinar cada
 * destino STOMP. Sem dependência de framework.
 */
public final class Notificacoes {

  private Notificacoes() {}

  /** Estado do assento mostrado no mapa. */
  public enum EstadoAssento {
    DISPONIVEL,
    RESERVADO,
    VENDIDO
  }

  /** Mudança de assentos num evento (difundida a quem está vendo o mapa). */
  public record MudancaAssentos(String eventoId, List<String> assentos, EstadoAssento estado) {}

  private static final Set<String> DO_PEDIDO =
      Set.of(
          "PedidoReservado",
          "PagamentoIniciado",
          "PagamentoRecusado",
          "PagamentoConfirmado",
          "PedidoExpirado",
          "EstornoSolicitado");

  /** Estado dos assentos depois de um evento de reserva; vazio se o tipo não muda o mapa. */
  public static Optional<EstadoAssento> estadoApos(String tipoReserva) {
    if (tipoReserva == null) {
      return Optional.empty();
    }
    return switch (tipoReserva) {
      case "ReservaCriada" -> Optional.of(EstadoAssento.RESERVADO);
      case "ReservaConfirmada" -> Optional.of(EstadoAssento.VENDIDO);
      case "ReservaExpirada", "ReservaLiberada" -> Optional.of(EstadoAssento.DISPONIVEL);
      default -> Optional.empty();
    };
  }

  /** O evento do Checkout interessa ao comprador (tela do pedido). */
  public static boolean avisaComprador(String tipoPedido) {
    return DO_PEDIDO.contains(tipoPedido);
  }

  /** O evento do Ticket interessa ao titular. */
  public static boolean avisaTitular(String tipoIngresso) {
    return "IngressoEmitido".equals(tipoIngresso);
  }

  /**
   * Regras de assinatura: o mapa de um evento é público (como o catálogo); a fila pessoal exige
   * usuário autenticado; qualquer outro destino é negado.
   */
  public static boolean podeAssinar(String destino, boolean autenticado) {
    if (destino == null) {
      return false;
    }
    if (destino.matches("/topic/eventos/[0-9a-fA-F-]{36}/assentos")) {
      return true;
    }
    return autenticado && destino.equals("/user/queue/pedidos");
  }
}
