package br.pucrs.pulsepass.inventory.adapters.out.persistence;

import br.pucrs.pulsepass.inventory.application.Visoes.AssentoSelecionado;
import br.pucrs.pulsepass.inventory.application.Visoes.AssentoView;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoDetalhe;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoResumo;
import br.pucrs.pulsepass.inventory.application.Visoes.ItemReservaView;
import br.pucrs.pulsepass.inventory.application.Visoes.LoteView;
import br.pucrs.pulsepass.inventory.application.Visoes.NovoEvento;
import br.pucrs.pulsepass.inventory.application.Visoes.Operador;
import br.pucrs.pulsepass.inventory.application.Visoes.ReservaView;
import br.pucrs.pulsepass.inventory.application.Visoes.SetorView;
import br.pucrs.pulsepass.inventory.application.port.InventarioRepositorio;
import br.pucrs.pulsepass.inventory.domain.Evento;
import br.pucrs.pulsepass.inventory.domain.Lote;
import br.pucrs.pulsepass.inventory.domain.PoliticaReserva;
import br.pucrs.pulsepass.inventory.domain.PoliticaReserva.EstadoReserva;
import br.pucrs.pulsepass.inventory.domain.Setor;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Adaptador JDBC do Inventário (PostgreSQL, banco {@code inv}). */
@Repository
public class JdbcInventarioRepositorio implements InventarioRepositorio {

  private static final long DURACAO_SEGUNDOS = PoliticaReserva.DURACAO.toSeconds();

  private final JdbcClient jdbc;
  private final JdbcTemplate template;

  public JdbcInventarioRepositorio(JdbcClient jdbc, JdbcTemplate template) {
    this.jdbc = jdbc;
    this.template = template;
  }

  // ------------------------------------------------------------------ eventos

  @Override
  public void inserirEvento(UUID id, UUID organizadorId, NovoEvento d) {
    jdbc.sql(
            """
        INSERT INTO evento (id, organizador_id, nome, descricao, local_nome, local_cidade,
                            categoria, imagem_url, inicio, estado)
        VALUES (:id, :org, :nome, :descricao, :localNome, :cidade, :categoria, :imagem, :inicio,
                'RASCUNHO')
        """)
        .param("id", id)
        .param("org", organizadorId)
        .param("nome", d.nome().strip())
        .param("descricao", d.descricao())
        .param("localNome", d.localNome())
        .param("cidade", d.cidade().strip())
        .param("categoria", d.categoria())
        .param("imagem", d.imagemUrl())
        .param("inicio", Timestamp.from(d.inicio()))
        .update();
  }

  @Override
  public Optional<Evento> carregarEvento(UUID id) {
    return jdbc.sql("SELECT id, organizador_id, nome, inicio, estado FROM evento WHERE id = :id")
        .param("id", id)
        .query(
            (rs, i) ->
                new Evento(
                    uuid(rs, "id"),
                    uuid(rs, "organizador_id"),
                    rs.getString("nome"),
                    instante(rs, "inicio"),
                    Evento.Estado.valueOf(rs.getString("estado"))))
        .optional();
  }

  @Override
  public void atualizarEstado(Evento e) {
    jdbc.sql("UPDATE evento SET estado = :estado, versao = versao + 1 WHERE id = :id")
        .param("estado", e.estado().name())
        .param("id", e.id())
        .update();
  }

  @Override
  public Optional<EventoDetalhe> detalhe(UUID id, Instant agora) {
    Optional<EventoDetalhe> base =
        jdbc.sql("SELECT * FROM evento WHERE id = :id")
            .param("id", id)
            .query(
                (rs, i) ->
                    new EventoDetalhe(
                        uuid(rs, "id"),
                        uuid(rs, "organizador_id"),
                        rs.getString("nome"),
                        rs.getString("descricao"),
                        rs.getString("local_nome"),
                        rs.getString("local_cidade"),
                        rs.getString("categoria"),
                        rs.getString("imagem_url"),
                        instante(rs, "inicio"),
                        rs.getString("estado"),
                        List.of(),
                        List.of()))
            .optional();
    return base.map(
        e ->
            new EventoDetalhe(
                e.id(),
                e.organizadorId(),
                e.nome(),
                e.descricao(),
                e.localNome(),
                e.cidade(),
                e.categoria(),
                e.imagemUrl(),
                e.inicio(),
                e.estado(),
                setores(id, agora),
                operadores(id)));
  }

  private List<SetorView> setores(UUID eventoId, Instant agora) {
    Map<UUID, List<LoteView>> lotes =
        jdbc
            .sql("SELECT * FROM lote WHERE evento_id = :e ORDER BY vende_de, preco_centavos")
            .param("e", eventoId)
            .query((rs, i) -> loteView(rs, agora))
            .list()
            .stream()
            .collect(Collectors.groupingBy(LoteView::setorId));
    return jdbc.sql(
            """
        SELECT s.*, (SELECT count(*) FROM assento a
                     WHERE a.setor_id = s.id AND a.estado = 'DISPONIVEL') AS disponiveis
        FROM setor s WHERE s.evento_id = :e ORDER BY s.nome
        """)
        .param("e", eventoId)
        .query(
            (rs, i) ->
                new SetorView(
                    uuid(rs, "id"),
                    rs.getString("nome"),
                    rs.getString("tipo"),
                    rs.getInt("fileiras"),
                    rs.getInt("assentos_por_fileira"),
                    rs.getInt("capacidade"),
                    rs.getInt("disponiveis"),
                    lotes.getOrDefault(uuid(rs, "id"), List.of())))
        .list();
  }

  private List<Operador> operadores(UUID eventoId) {
    return jdbc.sql("SELECT operador_id, operador_nome FROM operador_evento WHERE evento_id = :e")
        .param("e", eventoId)
        .query((rs, i) -> new Operador(uuid(rs, "operador_id"), rs.getString("operador_nome")))
        .list();
  }

  private static final String RESUMO =
      """
      SELECT e.id, e.nome, e.local_nome, e.local_cidade, e.categoria, e.imagem_url, e.inicio,
             e.estado,
             (SELECT min(l.preco_centavos) FROM lote l
               WHERE l.evento_id = e.id AND NOT l.encerrado AND l.vende_ate > :agora) AS menor,
             NOT EXISTS (SELECT 1 FROM assento a
                          WHERE a.evento_id = e.id AND a.estado = 'DISPONIVEL') AS esgotado
      FROM evento e
      """;

  @Override
  public List<EventoResumo> eventosDoOrganizador(UUID organizadorId, Instant agora) {
    return jdbc.sql(RESUMO + " WHERE e.organizador_id = :org ORDER BY e.inicio")
        .param("agora", Timestamp.from(agora))
        .param("org", organizadorId)
        .query((rs, i) -> resumo(rs))
        .list();
  }

  @Override
  public List<EventoResumo> catalogo(String termo, String cidade, Instant agora) {
    return jdbc.sql(
            RESUMO
                + """
         WHERE e.estado = 'PUBLICADO'
           AND (:termo = '' OR lower(e.nome) LIKE '%' || :termo || '%')
           AND (:cidade = '' OR lower(e.local_cidade) = :cidade)
         ORDER BY e.inicio
         LIMIT 200
        """)
        .param("agora", Timestamp.from(agora))
        .param("termo", termo)
        .param("cidade", cidade)
        .query((rs, i) -> resumo(rs))
        .list();
  }

  private EventoResumo resumo(ResultSet rs) throws SQLException {
    long menor = rs.getLong("menor");
    return new EventoResumo(
        uuid(rs, "id"),
        rs.getString("nome"),
        rs.getString("local_nome"),
        rs.getString("local_cidade"),
        rs.getString("categoria"),
        rs.getString("imagem_url"),
        instante(rs, "inicio"),
        rs.getString("estado"),
        rs.wasNull() ? null : menor,
        rs.getBoolean("esgotado"));
  }

  @Override
  public void inserirSetor(Setor s, List<Setor.Lugar> lugares) {
    jdbc.sql(
            """
        INSERT INTO setor (id, evento_id, nome, tipo, fileiras, assentos_por_fileira, capacidade)
        VALUES (:id, :e, :nome, :tipo, :f, :apf, :cap)
        """)
        .param("id", s.id())
        .param("e", s.eventoId())
        .param("nome", s.nome().strip())
        .param("tipo", s.tipo().name())
        .param("f", s.fileiras())
        .param("apf", s.assentosPorFileira())
        .param("cap", s.capacidade())
        .update();
    template.batchUpdate(
        "INSERT INTO assento (id, setor_id, evento_id, rotulo, fileira, numero, estado) "
            + "VALUES (?, ?, ?, ?, ?, ?, 'DISPONIVEL')",
        lugares,
        1000,
        (ps, l) -> {
          ps.setObject(1, l.id());
          ps.setObject(2, s.id());
          ps.setObject(3, s.eventoId());
          ps.setString(4, l.rotulo());
          ps.setInt(5, l.fileira());
          ps.setInt(6, l.numero());
        });
  }

  @Override
  public Optional<Setor> setor(UUID setorId) {
    return jdbc.sql("SELECT * FROM setor WHERE id = :id")
        .param("id", setorId)
        .query(
            (rs, i) ->
                new Setor(
                    uuid(rs, "id"),
                    uuid(rs, "evento_id"),
                    rs.getString("nome"),
                    Setor.Tipo.valueOf(rs.getString("tipo")),
                    rs.getInt("fileiras"),
                    rs.getInt("assentos_por_fileira"),
                    rs.getInt("capacidade")))
        .optional();
  }

  @Override
  public void inserirLote(Lote l, UUID eventoId) {
    jdbc.sql(
            """
        INSERT INTO lote (id, setor_id, evento_id, nome, preco_centavos, quantidade, vende_de,
                          vende_ate)
        VALUES (:id, :s, :e, :nome, :preco, :qtd, :de, :ate)
        """)
        .param("id", l.id())
        .param("s", l.setorId())
        .param("e", eventoId)
        .param("nome", l.nome().strip())
        .param("preco", l.precoCentavos())
        .param("qtd", l.quantidade())
        .param("de", Timestamp.from(l.vendeDe()))
        .param("ate", Timestamp.from(l.vendeAte()))
        .update();
  }

  @Override
  public Optional<Lote> lote(UUID loteId) {
    return jdbc.sql("SELECT * FROM lote WHERE id = :id")
        .param("id", loteId)
        .query((rs, i) -> lote(rs))
        .optional();
  }

  @Override
  public void encerrarLote(UUID loteId) {
    jdbc.sql("UPDATE lote SET encerrado = true WHERE id = :id").param("id", loteId).update();
  }

  @Override
  public int contarSetores(UUID eventoId) {
    return jdbc.sql("SELECT count(*) FROM setor WHERE evento_id = :e")
        .param("e", eventoId)
        .query(Integer.class)
        .single();
  }

  @Override
  public int contarLotes(UUID eventoId) {
    return jdbc.sql("SELECT count(*) FROM lote WHERE evento_id = :e")
        .param("e", eventoId)
        .query(Integer.class)
        .single();
  }

  @Override
  public List<AssentoView> assentos(UUID setorId) {
    return jdbc.sql(
            """
        SELECT id, rotulo, fileira, numero, estado FROM assento
        WHERE setor_id = :s ORDER BY fileira, numero
        """)
        .param("s", setorId)
        .query(
            (rs, i) ->
                new AssentoView(
                    uuid(rs, "id"),
                    rs.getString("rotulo"),
                    rs.getInt("fileira"),
                    rs.getInt("numero"),
                    rs.getString("estado")))
        .list();
  }

  @Override
  public void substituirOperadores(UUID eventoId, List<Operador> operadores) {
    jdbc.sql("DELETE FROM operador_evento WHERE evento_id = :e").param("e", eventoId).update();
    for (Operador o : operadores) {
      jdbc.sql(
              "INSERT INTO operador_evento (evento_id, operador_id, operador_nome) "
                  + "VALUES (:e, :o, :n) ON CONFLICT DO NOTHING")
          .param("e", eventoId)
          .param("o", o.id())
          .param("n", o.nome())
          .update();
    }
  }

  // ------------------------------------------------------------------ reservas

  @Override
  public Optional<ReservaView> reserva(UUID reservaId) {
    return carregarReserva("r.id = :id", reservaId);
  }

  @Override
  public Optional<ReservaView> reservaPorPedido(UUID pedidoId) {
    return carregarReserva("r.pedido_id = :id", pedidoId);
  }

  private Optional<ReservaView> carregarReserva(String filtro, UUID valor) {
    Optional<ReservaView> base =
        jdbc.sql("SELECT * FROM reserva r WHERE " + filtro)
            .param("id", valor)
            .query(
                (rs, i) ->
                    new ReservaView(
                        uuid(rs, "id"),
                        uuid(rs, "pedido_id"),
                        uuid(rs, "comprador_id"),
                        uuid(rs, "evento_id"),
                        rs.getString("estado"),
                        instante(rs, "criada_em"),
                        instante(rs, "expira_em"),
                        rs.getLong("versao"),
                        List.of()))
            .optional();
    return base.map(
        r ->
            new ReservaView(
                r.id(),
                r.pedidoId(),
                r.compradorId(),
                r.eventoId(),
                r.estado(),
                r.criadaEm(),
                r.expiraEm(),
                r.versao(),
                itens(r.id())));
  }

  private List<ItemReservaView> itens(UUID reservaId) {
    return jdbc.sql("SELECT * FROM item_reserva WHERE reserva_id = :r ORDER BY assento_id")
        .param("r", reservaId)
        .query(
            (rs, i) ->
                new ItemReservaView(
                    uuid(rs, "assento_id"),
                    uuid(rs, "lote_id"),
                    rs.getLong("preco_centavos"),
                    rs.getString("descricao")))
        .list();
  }

  @Override
  public List<AssentoSelecionado> assentosDoEvento(UUID eventoId, Collection<UUID> ids) {
    return jdbc.sql(
            """
        SELECT a.id, a.setor_id, s.nome AS setor_nome, a.rotulo, a.estado
        FROM assento a JOIN setor s ON s.id = a.setor_id
        WHERE a.evento_id = :e AND a.id IN (:ids)
        ORDER BY a.id
        """)
        .param("e", eventoId)
        .param("ids", ids)
        .query(
            (rs, i) ->
                new AssentoSelecionado(
                    uuid(rs, "id"),
                    uuid(rs, "setor_id"),
                    rs.getString("setor_nome"),
                    rs.getString("rotulo"),
                    rs.getString("estado")))
        .list();
  }

  @Override
  public Map<UUID, Lote> lotesAtivos(Collection<UUID> setores, Instant agora) {
    Map<UUID, Lote> ativos = new HashMap<>();
    jdbc.sql(
            """
        SELECT * FROM lote
        WHERE setor_id IN (:s) AND NOT encerrado AND vende_de <= :agora AND vende_ate > :agora
          AND reservados + vendidos < quantidade
        ORDER BY vende_de, preco_centavos
        """)
        .param("s", setores)
        .param("agora", Timestamp.from(agora))
        .query((rs, i) -> lote(rs))
        .list()
        .forEach(l -> ativos.putIfAbsent(l.setorId(), l));
    return ativos;
  }

  @Override
  public int bloquearAssentos(List<UUID> idsOrdenados, UUID reservaId) {
    // O subselect obtém os bloqueios de linha em ordem de id (sem deadlock). Uma transação
    // concorrente que chegar depois espera o bloqueio e, ao reavaliar, vê estado <> DISPONIVEL.
    return jdbc.sql(
            """
        UPDATE assento SET estado = 'RESERVADO', reserva_id = :r, versao = versao + 1
        WHERE id IN (SELECT id FROM assento
                     WHERE id IN (:ids) AND estado = 'DISPONIVEL'
                     ORDER BY id FOR UPDATE)
          AND estado = 'DISPONIVEL'
        """)
        .param("r", reservaId)
        .param("ids", idsOrdenados)
        .update();
  }

  @Override
  public boolean reservarNoLote(UUID loteId, int n) {
    return jdbc.sql(
                """
        UPDATE lote SET reservados = reservados + :n
        WHERE id = :id AND NOT encerrado AND reservados + vendidos + :n <= quantidade
        """)
            .param("n", n)
            .param("id", loteId)
            .update()
        == 1;
  }

  @Override
  public ReservaView inserirReserva(
      UUID id, UUID pedidoId, UUID compradorId, UUID eventoId, List<NovoItem> itens) {
    // Relógio do banco decide criada_em e expira_em (o mesmo relógio da confirmação).
    jdbc.sql(
            """
        INSERT INTO reserva (id, pedido_id, comprador_id, evento_id, estado, criada_em, expira_em)
        VALUES (:id, :p, :c, :e, 'ATIVA', now(), now() + make_interval(secs => :dur))
        """)
        .param("id", id)
        .param("p", pedidoId)
        .param("c", compradorId)
        .param("e", eventoId)
        .param("dur", DURACAO_SEGUNDOS)
        .update();
    for (NovoItem item : itens) {
      jdbc.sql(
              """
          INSERT INTO item_reserva (reserva_id, assento_id, lote_id, preco_centavos, descricao)
          VALUES (:r, :a, :l, :p, :d)
          """)
          .param("r", id)
          .param("a", item.assentoId())
          .param("l", item.loteId())
          .param("p", item.precoCentavos())
          .param("d", item.descricao())
          .update();
    }
    return reserva(id).orElseThrow();
  }

  @Override
  public boolean confirmar(UUID reservaId, UUID pedidoId) {
    return jdbc.sql(
                """
        UPDATE reserva SET estado = 'CONFIRMADA', versao = versao + 1
        WHERE id = :id AND pedido_id = :p AND estado = 'ATIVA' AND now() < expira_em
        """)
            .param("id", reservaId)
            .param("p", pedidoId)
            .update()
        == 1;
  }

  @Override
  public void venderAssentos(UUID reservaId) {
    jdbc.sql(
            """
        UPDATE assento SET estado = 'VENDIDO', versao = versao + 1
        WHERE reserva_id = :r AND estado = 'RESERVADO'
        """)
        .param("r", reservaId)
        .update();
  }

  @Override
  public boolean finalizarAtiva(UUID reservaId, EstadoReserva novo, boolean somenteVencida) {
    String condicao = somenteVencida ? " AND expira_em <= now()" : "";
    return jdbc.sql(
                "UPDATE reserva SET estado = :novo, versao = versao + 1 "
                    + "WHERE id = :id AND estado = 'ATIVA'"
                    + condicao)
            .param("novo", novo.name())
            .param("id", reservaId)
            .update()
        == 1;
  }

  @Override
  public void devolverAssentos(UUID reservaId) {
    jdbc.sql(
            """
        UPDATE assento SET estado = 'DISPONIVEL', reserva_id = NULL, versao = versao + 1
        WHERE reserva_id = :r AND estado = 'RESERVADO'
        """)
        .param("r", reservaId)
        .update();
  }

  @Override
  public void ajustarLotes(UUID reservaId, boolean venda) {
    String set =
        venda
            ? "reservados = l.reservados - q.n, vendidos = l.vendidos + q.n"
            : "reservados = l.reservados - q.n";
    jdbc.sql(
            "UPDATE lote l SET "
                + set
                + """
         FROM (SELECT lote_id, count(*) AS n FROM item_reserva
               WHERE reserva_id = :r GROUP BY lote_id) q
        WHERE l.id = q.lote_id
        """)
        .param("r", reservaId)
        .update();
  }

  @Override
  public List<UUID> travarReservasVencidas(int limite) {
    return jdbc.sql(
            """
        SELECT id FROM reserva
        WHERE estado = 'ATIVA' AND expira_em <= now()
        ORDER BY expira_em
        LIMIT :lim
        FOR UPDATE SKIP LOCKED
        """)
        .param("lim", limite)
        .query((rs, i) -> uuid(rs, "id"))
        .list();
  }

  // ------------------------------------------------------------------ mapeamento

  private static Lote lote(ResultSet rs) throws SQLException {
    return new Lote(
        uuid(rs, "id"),
        uuid(rs, "setor_id"),
        rs.getString("nome"),
        rs.getLong("preco_centavos"),
        rs.getInt("quantidade"),
        rs.getInt("reservados"),
        rs.getInt("vendidos"),
        instante(rs, "vende_de"),
        instante(rs, "vende_ate"),
        rs.getBoolean("encerrado"));
  }

  private static LoteView loteView(ResultSet rs, Instant agora) throws SQLException {
    Lote l = lote(rs);
    return new LoteView(
        l.id(),
        l.setorId(),
        l.nome(),
        l.precoCentavos(),
        l.quantidade(),
        l.reservados(),
        l.vendidos(),
        l.vendeDe(),
        l.vendeAte(),
        l.encerrado(),
        l.ativoEm(agora));
  }

  private static UUID uuid(ResultSet rs, String col) throws SQLException {
    return rs.getObject(col, UUID.class);
  }

  private static Instant instante(ResultSet rs, String col) throws SQLException {
    Timestamp t = rs.getTimestamp(col);
    return t == null ? null : t.toInstant();
  }
}
