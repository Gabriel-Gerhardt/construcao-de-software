package br.pucrs.pulsepass.commons.events;

/** Catálogo de tópicos (documento 3, seção 3.2). Convenção {@code <contexto>.<agregado>.v<N>}. */
public final class Topicos {

  public static final String IAM_CONTAS = "iam.contas.v1";
  public static final String INVENTARIO_CATALOGO = "inventario.catalogo.v1";
  public static final String INVENTARIO_RESERVAS = "inventario.reservas.v1";
  public static final String CHECKOUT_PEDIDOS = "checkout.pedidos.v1";
  public static final String INGRESSOS = "ingressos.v1";
  public static final String TELEMETRIA_NAVEGACAO = "telemetria.navegacao.v1";

  /** Sufixo da fila de mensagens mortas de cada tópico. */
  public static final String SUFIXO_DLQ = ".dlq";

  private Topicos() {}

  public static String dlq(String topico) {
    return topico + SUFIXO_DLQ;
  }
}
