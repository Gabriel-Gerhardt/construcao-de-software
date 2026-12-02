package br.pucrs.pulsepass.telemetry.adapters.out.persistence;

import br.pucrs.pulsepass.telemetry.application.port.Portas.EventoTel;
import br.pucrs.pulsepass.telemetry.application.port.Portas.PontoMinuto;
import br.pucrs.pulsepass.telemetry.application.port.Portas.TelemetriaRepositorio;
import br.pucrs.pulsepass.telemetry.application.port.Portas.Totais;
import br.pucrs.pulsepass.telemetry.application.port.Portas.VendaLote;
import br.pucrs.pulsepass.telemetry.domain.Contabilizacao.Incremento;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Agregados com UPSERT incremental (comutativo: a ordem de chegada não importa). */
@Repository
public class JdbcTelemetriaRepositorio implements TelemetriaRepositorio {

  private static final String SOMAS =
      """
      coalesce(sum(visualizacoes),0) v, coalesce(sum(checkouts),0) c, coalesce(sum(reservas),0) r,
      coalesce(sum(pagos),0) p, coalesce(sum(ingressos),0) i, coalesce(sum(expirados),0) e,
      coalesce(sum(liberadas),0) l, coalesce(sum(checkins),0) k,
      coalesce(sum(receita_centavos),0) rc""";

  private final JdbcClient jdbc;

  public JdbcTelemetriaRepositorio(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void salvarEvento(EventoTel e) {
    jdbc.sql(
            """
        INSERT INTO evento_tel (evento_id, organizador_id, nome, inicio, capacidade, estado)
        VALUES (?, ?, ?, ?, ?, ?)
        ON CONFLICT (evento_id) DO UPDATE SET organizador_id = EXCLUDED.organizador_id,
          nome = EXCLUDED.nome, inicio = EXCLUDED.inicio, capacidade = EXCLUDED.capacidade,
          estado = EXCLUDED.estado""")
        .params(
            e.eventoId(),
            e.organizadorId(),
            e.nome(),
            e.inicio() == null ? null : Timestamp.from(e.inicio()),
            e.capacidade(),
            e.estado())
        .update();
  }

  @Override
  public void salvarLote(UUID loteId, UUID eventoId, String nome, int quantidade) {
    jdbc.sql(
            """
        INSERT INTO lote_tel (lote_id, evento_id, nome, quantidade) VALUES (?, ?, ?, ?)
        ON CONFLICT (lote_id) DO UPDATE SET nome = EXCLUDED.nome,
          quantidade = EXCLUDED.quantidade""")
        .params(loteId, eventoId, nome, quantidade)
        .update();
  }

  @Override
  public Optional<EventoTel> evento(UUID eventoId) {
    return jdbc.sql("SELECT * FROM evento_tel WHERE evento_id = ?")
        .param(eventoId)
        .query(this::eventoTel)
        .optional();
  }

  @Override
  public List<EventoTel> eventosDoOrganizador(UUID organizadorId) {
    return jdbc.sql("SELECT * FROM evento_tel WHERE organizador_id = ? ORDER BY inicio")
        .param(organizadorId)
        .query(this::eventoTel)
        .list();
  }

  @Override
  public List<EventoTel> eventos() {
    return jdbc.sql("SELECT * FROM evento_tel ORDER BY inicio").query(this::eventoTel).list();
  }

  @Override
  public void somar(UUID eventoId, Instant minuto, Incremento n) {
    jdbc.sql(
            """
        INSERT INTO agregado_telemetria (evento_id, minuto, visualizacoes, checkouts, reservas,
          pagos, ingressos, expirados, liberadas, checkins, receita_centavos)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (evento_id, minuto) DO UPDATE SET
          visualizacoes = agregado_telemetria.visualizacoes + EXCLUDED.visualizacoes,
          checkouts = agregado_telemetria.checkouts + EXCLUDED.checkouts,
          reservas = agregado_telemetria.reservas + EXCLUDED.reservas,
          pagos = agregado_telemetria.pagos + EXCLUDED.pagos,
          ingressos = agregado_telemetria.ingressos + EXCLUDED.ingressos,
          expirados = agregado_telemetria.expirados + EXCLUDED.expirados,
          liberadas = agregado_telemetria.liberadas + EXCLUDED.liberadas,
          checkins = agregado_telemetria.checkins + EXCLUDED.checkins,
          receita_centavos = agregado_telemetria.receita_centavos + EXCLUDED.receita_centavos""")
        .params(
            eventoId,
            Timestamp.from(minuto),
            n.visualizacoes(),
            n.checkouts(),
            n.reservas(),
            n.pagos(),
            n.ingressos(),
            n.expirados(),
            n.liberadas(),
            n.checkins(),
            n.receitaCentavos())
        .update();
  }

  @Override
  public void somarVendaLote(UUID eventoId, UUID loteId, int vendidos, long receitaCentavos) {
    jdbc.sql(
            """
        INSERT INTO venda_lote (evento_id, lote_id, vendidos, receita_centavos)
        VALUES (?, ?, ?, ?)
        ON CONFLICT (evento_id, lote_id) DO UPDATE SET
          vendidos = venda_lote.vendidos + EXCLUDED.vendidos,
          receita_centavos = venda_lote.receita_centavos + EXCLUDED.receita_centavos""")
        .params(eventoId, loteId, vendidos, receitaCentavos)
        .update();
  }

  @Override
  public void contarOrganizador(String tipo) {
    jdbc.sql(
            """
        INSERT INTO contador_conta (tipo, quantidade) VALUES (?, 1)
        ON CONFLICT (tipo) DO UPDATE SET quantidade = contador_conta.quantidade + 1""")
        .param(tipo)
        .update();
  }

  @Override
  public Totais totais(UUID eventoId) {
    return jdbc.sql("SELECT " + SOMAS + " FROM agregado_telemetria WHERE evento_id = ?")
        .param(eventoId)
        .query(this::mapearTotais)
        .single();
  }

  @Override
  public Totais totaisPlataforma() {
    return jdbc.sql("SELECT " + SOMAS + " FROM agregado_telemetria")
        .query(this::mapearTotais)
        .single();
  }

  @Override
  public List<PontoMinuto> serie(UUID eventoId, Instant desde) {
    return jdbc.sql(
            """
        SELECT minuto, visualizacoes, reservas, pagos, receita_centavos FROM agregado_telemetria
        WHERE evento_id = ? AND minuto >= ? ORDER BY minuto""")
        .params(eventoId, Timestamp.from(desde))
        .query(
            (rs, n) ->
                new PontoMinuto(
                    rs.getTimestamp("minuto").toInstant(),
                    rs.getLong("visualizacoes"),
                    rs.getLong("reservas"),
                    rs.getLong("pagos"),
                    rs.getLong("receita_centavos")))
        .list();
  }

  @Override
  public List<VendaLote> vendasPorLote(UUID eventoId) {
    return jdbc.sql(
            """
        SELECT l.lote_id, l.nome, l.quantidade, coalesce(v.vendidos,0) vendidos,
               coalesce(v.receita_centavos,0) receita
        FROM lote_tel l LEFT JOIN venda_lote v ON v.lote_id = l.lote_id AND v.evento_id = l.evento_id
        WHERE l.evento_id = ?
        UNION ALL
        SELECT v.lote_id, 'Lote', 0, v.vendidos, v.receita_centavos FROM venda_lote v
        WHERE v.evento_id = ? AND NOT EXISTS (SELECT 1 FROM lote_tel l WHERE l.lote_id = v.lote_id)
        ORDER BY 2""")
        .params(eventoId, eventoId)
        .query(
            (rs, n) ->
                new VendaLote(
                    rs.getObject(1, UUID.class),
                    rs.getString(2),
                    rs.getInt(3),
                    rs.getLong(4),
                    rs.getLong(5)))
        .list();
  }

  @Override
  public long organizadores(String tipo) {
    return jdbc.sql("SELECT coalesce(max(quantidade),0) FROM contador_conta WHERE tipo = ?")
        .param(tipo)
        .query(Long.class)
        .single();
  }

  private Totais mapearTotais(ResultSet rs, int n) throws SQLException {
    return new Totais(
        rs.getLong("v"),
        rs.getLong("c"),
        rs.getLong("r"),
        rs.getLong("p"),
        rs.getLong("i"),
        rs.getLong("e"),
        rs.getLong("l"),
        rs.getLong("k"),
        rs.getLong("rc"));
  }

  private EventoTel eventoTel(ResultSet rs, int n) throws SQLException {
    Timestamp ini = rs.getTimestamp("inicio");
    return new EventoTel(
        rs.getObject("evento_id", UUID.class),
        rs.getObject("organizador_id", UUID.class),
        rs.getString("nome"),
        ini == null ? null : ini.toInstant(),
        rs.getInt("capacidade"),
        rs.getString("estado"));
  }
}
