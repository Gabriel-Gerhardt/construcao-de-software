package br.pucrs.pulsepass.commons.events;

import java.util.Map;
import java.util.UUID;

/**
 * Fato de domínio ainda não serializado. Os casos de uso criam {@code DomainEvent}; o {@code
 * OutboxWriter} transforma em {@link EventEnvelope} e grava na mesma transação do estado.
 *
 * @param topico tópico Kafka de destino (ex.: {@code checkout.pedidos.v1})
 * @param chave chave de partição (identificador do agregado)
 * @param tipo tipo do evento (ex.: {@code PagamentoConfirmado})
 * @param agregadoId identificador do agregado
 * @param agregadoVersao versão do agregado após a mudança
 * @param correlationId correlação (normalmente o pedido)
 * @param dados conteúdo específico do tipo
 */
public record DomainEvent(
    String topico,
    String chave,
    String tipo,
    UUID agregadoId,
    long agregadoVersao,
    UUID correlationId,
    Map<String, Object> dados) {

  public DomainEvent {
    if (topico == null || topico.isBlank()) {
      throw new IllegalArgumentException("topico é obrigatório");
    }
    if (chave == null || chave.isBlank()) {
      throw new IllegalArgumentException("chave é obrigatória");
    }
    if (tipo == null || tipo.isBlank()) {
      throw new IllegalArgumentException("tipo é obrigatório");
    }
    dados = dados == null ? Map.of() : Map.copyOf(dados);
  }
}
