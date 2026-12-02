package br.pucrs.pulsepass.checkout.adapters.out.persistence;

import br.pucrs.pulsepass.checkout.application.port.Portas.Comprador;
import br.pucrs.pulsepass.checkout.application.port.Portas.PedidoRepositorio;
import br.pucrs.pulsepass.checkout.domain.Pagamento;
import br.pucrs.pulsepass.checkout.domain.Pedido;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Adaptador JDBC de pedidos e pagamentos (banco {@code chk}). */
@Repository
public class JdbcPedidoRepositorio implements PedidoRepositorio {

  private final JdbcClient jdbc;

  public JdbcPedidoRepositorio(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void inserir(Pedido p, Comprador c, String chave) {
    jdbc.sql(
            """
        INSERT INTO pedido (id, comprador_id, comprador_nome, comprador_email, evento_id, estado,
                            total_centavos, chave_idempotencia, versao)
        VALUES (:id, :c, :nome, :email, :e, :estado, 0, :chave, :versao)
        """)
        .param("id", p.id())
        .param("c", c.id())
        .param("nome", c.nome())
        .param("email", c.email())
        .param("e", p.eventoId())
        .param("estado", p.estado().name())
        .param("chave", chave)
        .param("versao", p.versao())
        .update();
  }

  @Override
  public Optional<Pedido> buscar(UUID id) {
    return carregar("id = :v", id);
  }

  @Override
  public Optional<Pedido> buscarPorChave(UUID compradorId, String chave) {
    return jdbc.sql("SELECT id FROM pedido WHERE comprador_id = :c AND chave_idempotencia = :k")
        .param("c", compradorId)
        .param("k", chave)
        .query(UUID.class)
        .optional()
        .flatMap(this::buscar);
  }

  @Override
  public Optional<Comprador> comprador(UUID pedidoId) {
    return jdbc.sql(
            "SELECT comprador_id, comprador_nome, comprador_email FROM pedido " + "WHERE id = :id")
        .param("id", pedidoId)
        .query(
            (rs, i) ->
                new Comprador(
                    rs.getObject("comprador_id", UUID.class),
                    rs.getString("comprador_nome"),
                    rs.getString("comprador_email")))
        .optional();
  }

  @Override
  public List<Pedido> doComprador(UUID compradorId) {
    return jdbc
        .sql("SELECT id FROM pedido WHERE comprador_id = :c ORDER BY criado_em DESC " + "LIMIT 50")
        .param("c", compradorId)
        .query(UUID.class)
        .list()
        .stream()
        .map(id -> buscar(id).orElseThrow())
        .toList();
  }

  private Optional<Pedido> carregar(String filtro, Object valor) {
    Optional<Pedido> base =
        jdbc.sql("SELECT * FROM pedido WHERE " + filtro)
            .param("v", valor)
            .query((rs, i) -> pedido(rs, List.of()))
            .optional();
    return base.map(
        p ->
            new Pedido(
                p.id(),
                p.compradorId(),
                p.eventoId(),
                p.reservaId(),
                p.estado(),
                p.motivo(),
                p.totalCentavos(),
                p.expiraEm(),
                p.versao(),
                itens(p.id())));
  }

  private List<Pedido.Item> itens(UUID pedidoId) {
    return jdbc.sql("SELECT * FROM item_pedido WHERE pedido_id = :p ORDER BY descricao")
        .param("p", pedidoId)
        .query(
            (rs, i) ->
                new Pedido.Item(
                    rs.getObject("id", UUID.class),
                    rs.getObject("assento_id", UUID.class),
                    rs.getObject("lote_id", UUID.class),
                    rs.getLong("preco_centavos"),
                    rs.getString("descricao")))
        .list();
  }

  @Override
  public boolean atualizar(Pedido p, long versaoAnterior) {
    int linhas =
        jdbc.sql(
                """
        UPDATE pedido SET estado = :estado, motivo_expiracao = :motivo, reserva_id = :reserva,
               total_centavos = :total, expira_em = :expira, versao = :versao, atualizado_em = now()
        WHERE id = :id AND versao = :anterior
        """)
            .param("estado", p.estado().name())
            .param("motivo", p.motivo() == null ? null : p.motivo().name())
            .param("reserva", p.reservaId())
            .param("total", p.totalCentavos())
            .param("expira", p.expiraEm() == null ? null : Timestamp.from(p.expiraEm()))
            .param("versao", p.versao())
            .param("id", p.id())
            .param("anterior", versaoAnterior)
            .update();
    if (linhas == 1 && !p.itens().isEmpty()) {
      int gravados =
          jdbc.sql("SELECT count(*) FROM item_pedido WHERE pedido_id = :p")
              .param("p", p.id())
              .query(Integer.class)
              .single();
      if (gravados == 0) {
        for (Pedido.Item item : p.itens()) {
          jdbc.sql(
                  """
              INSERT INTO item_pedido (id, pedido_id, assento_id, lote_id, preco_centavos, descricao)
              VALUES (:id, :p, :a, :l, :preco, :d)
              """)
              .param("id", item.id())
              .param("p", p.id())
              .param("a", item.assentoId())
              .param("l", item.loteId())
              .param("preco", item.precoCentavos())
              .param("d", item.descricao())
              .update();
        }
      }
    }
    return linhas == 1;
  }

  @Override
  public List<UUID> aguardandoParados(Instant limite, int max) {
    return jdbc.sql(
            "SELECT id FROM pedido WHERE estado = 'AGUARDANDO' AND atualizado_em < :l "
                + "ORDER BY atualizado_em LIMIT :max")
        .param("l", Timestamp.from(limite))
        .param("max", max)
        .query(UUID.class)
        .list();
  }

  @Override
  public void inserirPagamento(Pagamento p) {
    jdbc.sql(
            "INSERT INTO pagamento (id, pedido_id, estado, valor_centavos) "
                + "VALUES (:id, :p, :e, :v)")
        .param("id", p.id())
        .param("p", p.pedidoId())
        .param("e", p.estado().name())
        .param("v", p.valorCentavos())
        .update();
  }

  @Override
  public boolean mudarPagamento(
      UUID id, Pagamento.Estado de, Pagamento.Estado para, String referencia) {
    if (!de.podeIrPara(para)) {
      throw new IllegalStateException("Pagamento " + de + " não pode ir para " + para);
    }
    return jdbc.sql(
                """
        UPDATE pagamento SET estado = :para,
               referencia_gateway = COALESCE(:ref, referencia_gateway), atualizado_em = now()
        WHERE id = :id AND estado = :de
        """)
            .param("para", para.name())
            .param("ref", referencia)
            .param("id", id)
            .param("de", de.name())
            .update()
        == 1;
  }

  @Override
  public Optional<Pagamento> pagamentoAtivo(UUID pedidoId) {
    return jdbc.sql(
            "SELECT * FROM pagamento WHERE pedido_id = :p "
                + "AND estado IN ('AUTORIZANDO','AUTORIZADO','CAPTURADO') ORDER BY criado_em DESC "
                + "LIMIT 1")
        .param("p", pedidoId)
        .query((rs, i) -> pagamento(rs))
        .optional();
  }

  @Override
  public Optional<Pagamento> ultimoPagamento(UUID pedidoId) {
    return jdbc.sql("SELECT * FROM pagamento WHERE pedido_id = :p ORDER BY criado_em DESC LIMIT 1")
        .param("p", pedidoId)
        .query((rs, i) -> pagamento(rs))
        .optional();
  }

  private static Pagamento pagamento(ResultSet rs) throws SQLException {
    return new Pagamento(
        rs.getObject("id", UUID.class),
        rs.getObject("pedido_id", UUID.class),
        Pagamento.Estado.valueOf(rs.getString("estado")),
        rs.getLong("valor_centavos"),
        rs.getString("referencia_gateway"));
  }

  private static Pedido pedido(ResultSet rs, List<Pedido.Item> itens) throws SQLException {
    String motivo = rs.getString("motivo_expiracao");
    Timestamp expira = rs.getTimestamp("expira_em");
    return new Pedido(
        rs.getObject("id", UUID.class),
        rs.getObject("comprador_id", UUID.class),
        rs.getObject("evento_id", UUID.class),
        rs.getObject("reserva_id", UUID.class),
        Pedido.Estado.valueOf(rs.getString("estado")),
        motivo == null ? null : Pedido.Motivo.valueOf(motivo),
        rs.getLong("total_centavos"),
        expira == null ? null : expira.toInstant(),
        rs.getLong("versao"),
        itens);
  }
}
