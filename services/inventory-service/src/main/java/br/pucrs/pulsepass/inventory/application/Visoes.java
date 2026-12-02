package br.pucrs.pulsepass.inventory.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Modelos de leitura e de entrada dos casos de uso do Inventário. */
public final class Visoes {

  private Visoes() {}

  /** Dados para criar evento (US09). */
  public record NovoEvento(
      String nome,
      String descricao,
      String localNome,
      String cidade,
      String categoria,
      String imagemUrl,
      Instant inicio) {}

  /** Cartão do catálogo (US14). */
  public record EventoResumo(
      UUID id,
      String nome,
      String localNome,
      String cidade,
      String categoria,
      String imagemUrl,
      Instant inicio,
      String estado,
      Long menorPrecoCentavos,
      boolean esgotado) {}

  /** Detalhe do evento com setores e lotes (US15). */
  public record EventoDetalhe(
      UUID id,
      UUID organizadorId,
      String nome,
      String descricao,
      String localNome,
      String cidade,
      String categoria,
      String imagemUrl,
      Instant inicio,
      String estado,
      List<SetorView> setores,
      List<Operador> operadores) {}

  /** Setor com contagem de disponíveis e seus lotes. */
  public record SetorView(
      UUID id,
      String nome,
      String tipo,
      int fileiras,
      int assentosPorFileira,
      int capacidade,
      int disponiveis,
      List<LoteView> lotes) {}

  /** Lote com estado de venda calculado no instante da consulta. */
  public record LoteView(
      UUID id,
      UUID setorId,
      String nome,
      long precoCentavos,
      int quantidade,
      int reservados,
      int vendidos,
      Instant vendeDe,
      Instant vendeAte,
      boolean encerrado,
      boolean ativo) {}

  /** Lugar do mapa (US17). */
  public record AssentoView(UUID id, String rotulo, int fileira, int numero, String estado) {}

  /** Operador vinculado ao evento (US29). */
  public record Operador(UUID id, String nome) {}

  /** Assento selecionado com dados para precificação e descrição. */
  public record AssentoSelecionado(
      UUID id, UUID setorId, String setorNome, String rotulo, String estado) {}

  /** Item da reserva. */
  public record ItemReservaView(
      UUID assentoId, UUID loteId, long precoCentavos, String descricao) {}

  /** Reserva. */
  public record ReservaView(
      UUID id,
      UUID pedidoId,
      UUID compradorId,
      UUID eventoId,
      String estado,
      Instant criadaEm,
      Instant expiraEm,
      long versao,
      List<ItemReservaView> itens) {

    public long totalCentavos() {
      return itens.stream().mapToLong(ItemReservaView::precoCentavos).sum();
    }

    public List<UUID> assentos() {
      return itens.stream().map(ItemReservaView::assentoId).toList();
    }
  }
}
