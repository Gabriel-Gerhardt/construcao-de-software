package br.pucrs.pulsepass.inventory.application;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoDetalhe;
import br.pucrs.pulsepass.inventory.application.Visoes.Operador;
import br.pucrs.pulsepass.inventory.application.Visoes.ReservaView;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Fábrica dos eventos publicados pelo Inventário (documento 3, seção 3.2). */
final class EventosInventario {

  private EventosInventario() {}

  static DomainEvent reserva(String tipo, ReservaView r, String motivo) {
    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("reservaId", r.id().toString());
    dados.put("pedidoId", r.pedidoId().toString());
    dados.put("compradorId", r.compradorId().toString());
    dados.put("eventoId", r.eventoId().toString());
    dados.put("expiraEm", r.expiraEm().toString());
    dados.put("assentos", r.assentos().stream().map(UUID::toString).toList());
    dados.put(
        "itens",
        r.itens().stream()
            .map(
                i ->
                    Map.of(
                        "assentoId", i.assentoId().toString(),
                        "loteId", i.loteId().toString(),
                        "precoCentavos", i.precoCentavos(),
                        "descricao", i.descricao()))
            .toList());
    dados.put("totalCentavos", r.totalCentavos());
    if (motivo != null) {
      dados.put("motivo", motivo);
    }
    return new DomainEvent(
        Topicos.INVENTARIO_RESERVAS,
        r.id().toString(),
        tipo,
        r.id(),
        r.versao(),
        r.pedidoId(),
        dados);
  }

  static DomainEvent eventoPublicado(String tipo, EventoDetalhe e) {
    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("eventoId", e.id().toString());
    dados.put("organizadorId", e.organizadorId().toString());
    dados.put("nome", e.nome());
    dados.put("inicio", e.inicio().toString());
    dados.put("localNome", e.localNome() == null ? "" : e.localNome());
    dados.put("cidade", e.cidade());
    dados.put("capacidade", e.setores().stream().mapToInt(Visoes.SetorView::capacidade).sum());
    // Nomes e quantidades dos lotes para o painel de vendas por lote (US34). Campo aditivo.
    dados.put(
        "lotes",
        e.setores().stream()
            .flatMap(
                st ->
                    st.lotes().stream()
                        .map(
                            l ->
                                Map.of(
                                    "loteId", l.id().toString(),
                                    "nome", st.nome() + " - " + l.nome(),
                                    "quantidade", l.quantidade(),
                                    "precoCentavos", l.precoCentavos())))
            .toList());
    return new DomainEvent(
        Topicos.INVENTARIO_CATALOGO, e.id().toString(), tipo, e.id(), 1, e.id(), dados);
  }

  static DomainEvent operadores(
      UUID eventoId, UUID organizadorId, String nome, List<Operador> ops) {
    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("eventoId", eventoId.toString());
    dados.put("organizadorId", organizadorId.toString());
    dados.put("nome", nome);
    dados.put(
        "operadores",
        ops.stream()
            .map(o -> Map.of("id", o.id().toString(), "nome", o.nome() == null ? "" : o.nome()))
            .toList());
    return new DomainEvent(
        Topicos.INVENTARIO_CATALOGO,
        eventoId.toString(),
        "OperadoresAtribuidos",
        eventoId,
        System.currentTimeMillis(),
        eventoId,
        dados);
  }
}
