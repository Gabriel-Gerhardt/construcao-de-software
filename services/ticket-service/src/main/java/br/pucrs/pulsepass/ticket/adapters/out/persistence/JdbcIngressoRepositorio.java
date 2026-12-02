package br.pucrs.pulsepass.ticket.adapters.out.persistence;

import br.pucrs.pulsepass.ticket.application.port.Portas.EventoProjecao;
import br.pucrs.pulsepass.ticket.application.port.Portas.Ingresso;
import br.pucrs.pulsepass.ticket.application.port.Portas.IngressoRepositorio;
import br.pucrs.pulsepass.ticket.application.port.Portas.JobPdf;
import br.pucrs.pulsepass.ticket.application.port.Portas.NovoIngresso;
import br.pucrs.pulsepass.ticket.domain.Validacao.EstadoIngresso;
import br.pucrs.pulsepass.ticket.domain.Validacao.Resultado;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Adaptador JDBC do Ticket Service (banco {@code tkt}). */
@Repository
public class JdbcIngressoRepositorio implements IngressoRepositorio {

  private final JdbcClient jdbc;

  public JdbcIngressoRepositorio(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean inserirComJob(NovoIngresso i) {
    int n =
        jdbc.sql(
                """
        INSERT INTO ingresso (id, item_pedido_id, pedido_id, evento_id, titular_id, titular_nome,
                              titular_email, setor_assento, codigo, estado)
        VALUES (:id, :item, :pedido, :evento, :titular, :nome, :email, :setor, :codigo, 'PENDENTE')
        ON CONFLICT (item_pedido_id) DO NOTHING
        """)
            .param("id", i.id())
            .param("item", i.itemPedidoId())
            .param("pedido", i.pedidoId())
            .param("evento", i.eventoId())
            .param("titular", i.titularId())
            .param("nome", i.titularNome())
            .param("email", i.titularEmail())
            .param("setor", i.setorAssento())
            .param("codigo", i.codigo())
            .update();
    if (n == 1) {
      jdbc.sql("INSERT INTO job_pdf (ingresso_id, estado) VALUES (:id, 'PENDENTE')")
          .param("id", i.id())
          .update();
    }
    return n == 1;
  }

  @Override
  public Optional<Ingresso> buscar(UUID id) {
    return jdbc.sql("SELECT * FROM ingresso WHERE id = :id")
        .param("id", id)
        .query((rs, n) -> ingresso(rs))
        .optional();
  }

  @Override
  public Optional<Ingresso> buscarPorCodigo(String codigo) {
    return jdbc.sql("SELECT * FROM ingresso WHERE codigo = :c")
        .param("c", codigo)
        .query((rs, n) -> ingresso(rs))
        .optional();
  }

  @Override
  public List<Ingresso> doTitular(UUID titularId) {
    return jdbc.sql("SELECT * FROM ingresso WHERE titular_id = :t ORDER BY criado_em DESC")
        .param("t", titularId)
        .query((rs, n) -> ingresso(rs))
        .list();
  }

  @Override
  public List<JobPdf> travarJobsPendentes(int limite) {
    return jdbc.sql(
            """
        SELECT ingresso_id, tentativas FROM job_pdf
        WHERE estado = 'PENDENTE' AND proxima_tentativa <= now()
        ORDER BY proxima_tentativa LIMIT :lim
        FOR UPDATE SKIP LOCKED
        """)
        .param("lim", limite)
        .query(
            (rs, n) -> new JobPdf(rs.getObject("ingresso_id", UUID.class), rs.getInt("tentativas")))
        .list();
  }

  @Override
  public void marcarEmitido(UUID id, Instant emitidoEm, String qr, String caminhoPdf) {
    jdbc.sql(
            """
        UPDATE ingresso SET estado = 'EMITIDO', emitido_em = :em, assinatura_qr = :qr,
               caminho_pdf = :pdf
        WHERE id = :id AND estado = 'PENDENTE'
        """)
        .param("em", Timestamp.from(emitidoEm))
        .param("qr", qr)
        .param("pdf", caminhoPdf)
        .param("id", id)
        .update();
    jdbc.sql(
            "UPDATE job_pdf SET estado = 'CONCLUIDO', tentativas = tentativas + 1 "
                + "WHERE ingresso_id = :id")
        .param("id", id)
        .update();
  }

  @Override
  public void registrarFalhaJob(UUID id, String erro, int maxTentativas) {
    jdbc.sql(
            """
        UPDATE job_pdf SET tentativas = tentativas + 1, ultimo_erro = :erro,
               estado = CASE WHEN tentativas + 1 >= :max THEN 'FALHOU' ELSE 'PENDENTE' END,
               proxima_tentativa = now() + make_interval(secs => power(2, tentativas))
        WHERE ingresso_id = :id
        """)
        .param("erro", erro == null ? "" : erro.substring(0, Math.min(erro.length(), 500)))
        .param("max", maxTentativas)
        .param("id", id)
        .update();
  }

  @Override
  public boolean marcarUtilizado(UUID id, Instant quando) {
    return jdbc.sql(
                "UPDATE ingresso SET estado = 'UTILIZADO', utilizado_em = :q "
                    + "WHERE id = :id AND estado = 'EMITIDO'")
            .param("q", Timestamp.from(quando))
            .param("id", id)
            .update()
        == 1;
  }

  @Override
  public void registrarValidacao(
      UUID id, UUID ingressoId, UUID eventoId, UUID operadorId, Resultado resultado) {
    jdbc.sql(
            "INSERT INTO validacao (id, ingresso_id, evento_id, operador_id, resultado) "
                + "VALUES (:id, :i, :e, :o, :r)")
        .param("id", id)
        .param("i", ingressoId)
        .param("e", eventoId)
        .param("o", operadorId)
        .param("r", resultado.name())
        .update();
  }

  @Override
  public void salvarEvento(EventoProjecao e) {
    jdbc.sql(
            """
        INSERT INTO evento_projecao (evento_id, organizador_id, nome, inicio, local_nome, cidade,
                                     estado)
        VALUES (:id, :org, :nome, :inicio, :local, :cidade, :estado)
        ON CONFLICT (evento_id) DO UPDATE SET
          organizador_id = COALESCE(EXCLUDED.organizador_id, evento_projecao.organizador_id),
          nome = EXCLUDED.nome,
          inicio = COALESCE(EXCLUDED.inicio, evento_projecao.inicio),
          local_nome = COALESCE(NULLIF(EXCLUDED.local_nome, ''), evento_projecao.local_nome),
          cidade = COALESCE(NULLIF(EXCLUDED.cidade, ''), evento_projecao.cidade),
          estado = EXCLUDED.estado
        """)
        .param("id", e.eventoId())
        .param("org", e.organizadorId())
        .param("nome", e.nome())
        .param("inicio", e.inicio() == null ? null : Timestamp.from(e.inicio()))
        .param("local", e.localNome())
        .param("cidade", e.cidade())
        .param("estado", e.estado())
        .update();
  }

  @Override
  public Optional<EventoProjecao> evento(UUID eventoId) {
    return jdbc.sql("SELECT * FROM evento_projecao WHERE evento_id = :e")
        .param("e", eventoId)
        .query((rs, n) -> evento(rs))
        .optional();
  }

  @Override
  public void substituirOperadores(UUID eventoId, List<UUID> operadores) {
    jdbc.sql("DELETE FROM operador_projecao WHERE evento_id = :e").param("e", eventoId).update();
    for (UUID o : operadores) {
      jdbc.sql(
              "INSERT INTO operador_projecao (evento_id, operador_id) VALUES (:e, :o) "
                  + "ON CONFLICT DO NOTHING")
          .param("e", eventoId)
          .param("o", o)
          .update();
    }
  }

  @Override
  public boolean operadorVinculado(UUID eventoId, UUID operadorId) {
    return jdbc.sql(
                "SELECT count(*) FROM operador_projecao WHERE evento_id = :e "
                    + "AND operador_id = :o")
            .param("e", eventoId)
            .param("o", operadorId)
            .query(Integer.class)
            .single()
        > 0;
  }

  @Override
  public List<EventoProjecao> eventosDoOperador(UUID operadorId) {
    return jdbc.sql(
            """
        SELECT e.* FROM evento_projecao e
        JOIN operador_projecao o ON o.evento_id = e.evento_id
        WHERE o.operador_id = :o ORDER BY e.inicio
        """)
        .param("o", operadorId)
        .query((rs, n) -> evento(rs))
        .list();
  }

  @Override
  public String prepararNotificacao(UUID id, UUID ingressoId, String canal, String messageId) {
    jdbc.sql(
            """
        INSERT INTO notificacao (id, ingresso_id, canal, estado, message_id)
        VALUES (:id, :i, :c, 'PENDENTE', :m)
        ON CONFLICT (ingresso_id, canal) DO NOTHING
        """)
        .param("id", id)
        .param("i", ingressoId)
        .param("c", canal)
        .param("m", messageId)
        .update();
    return jdbc.sql("SELECT estado FROM notificacao WHERE ingresso_id = :i AND canal = :c")
        .param("i", ingressoId)
        .param("c", canal)
        .query(String.class)
        .single();
  }

  @Override
  public void concluirNotificacao(UUID ingressoId, String canal, boolean enviada) {
    jdbc.sql(
            """
        UPDATE notificacao SET estado = :e, tentativas = tentativas + 1, atualizado_em = now()
        WHERE ingresso_id = :i AND canal = :c
        """)
        .param("e", enviada ? "ENVIADA" : "FALHOU")
        .param("i", ingressoId)
        .param("c", canal)
        .update();
  }

  private static EventoProjecao evento(ResultSet rs) throws SQLException {
    Timestamp inicio = rs.getTimestamp("inicio");
    return new EventoProjecao(
        rs.getObject("evento_id", UUID.class),
        rs.getObject("organizador_id", UUID.class),
        rs.getString("nome"),
        inicio == null ? null : inicio.toInstant(),
        rs.getString("local_nome"),
        rs.getString("cidade"),
        rs.getString("estado"));
  }

  private static Ingresso ingresso(ResultSet rs) throws SQLException {
    Timestamp emitido = rs.getTimestamp("emitido_em");
    Timestamp usado = rs.getTimestamp("utilizado_em");
    return new Ingresso(
        rs.getObject("id", UUID.class),
        rs.getObject("item_pedido_id", UUID.class),
        rs.getObject("pedido_id", UUID.class),
        rs.getObject("evento_id", UUID.class),
        rs.getObject("titular_id", UUID.class),
        rs.getString("titular_nome"),
        rs.getString("titular_email"),
        rs.getString("setor_assento"),
        rs.getString("codigo"),
        EstadoIngresso.valueOf(rs.getString("estado")),
        emitido == null ? null : emitido.toInstant(),
        usado == null ? null : usado.toInstant(),
        rs.getString("assinatura_qr"),
        rs.getString("caminho_pdf"));
  }
}
