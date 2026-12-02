package br.pucrs.pulsepass.iam.adapters.out.persistence;

import br.pucrs.pulsepass.iam.application.port.Portas.Auditoria;
import br.pucrs.pulsepass.iam.application.port.Portas.IamRepositorio;
import br.pucrs.pulsepass.iam.application.port.Portas.UsuarioResumo;
import br.pucrs.pulsepass.iam.domain.Papel;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador;
import br.pucrs.pulsepass.iam.domain.SolicitacaoOrganizador.Estado;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Persistência do IAM com JDBC. */
@Repository
public class JdbcIamRepositorio implements IamRepositorio {

  private final JdbcClient jdbc;

  public JdbcIamRepositorio(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void upsertUsuario(UUID id, String nome, String email, Set<Papel> papeis) {
    jdbc.sql(
            """
        INSERT INTO usuario (id, nome_exibicao, email, atualizado_em) VALUES (?, ?, ?, now())
        ON CONFLICT (id) DO UPDATE SET nome_exibicao = EXCLUDED.nome_exibicao,
          email = EXCLUDED.email, atualizado_em = now()""")
        .params(id, nome, email)
        .update();
    jdbc.sql("DELETE FROM perfil_papel WHERE usuario_id = ?").param(id).update();
    for (Papel p : papeis) {
      jdbc.sql("INSERT INTO perfil_papel (usuario_id, papel) VALUES (?, ?)")
          .params(id, p.name())
          .update();
    }
  }

  @Override
  public List<UsuarioResumo> usuarios(String busca, int limite) {
    String filtro = busca == null || busca.isBlank() ? "%" : "%" + busca.trim().toLowerCase() + "%";
    Map<UUID, UsuarioResumo> r = new LinkedHashMap<>();
    jdbc.sql(
            """
        SELECT u.id, u.nome_exibicao, u.email, p.papel FROM usuario u
        LEFT JOIN perfil_papel p ON p.usuario_id = u.id
        WHERE u.id IN (SELECT id FROM usuario WHERE lower(coalesce(nome_exibicao,'')) LIKE ?
                         OR lower(coalesce(email,'')) LIKE ? ORDER BY nome_exibicao LIMIT ?)
        ORDER BY u.nome_exibicao, u.id""")
        .params(filtro, filtro, limite)
        .query(
            rs -> {
              UUID id = rs.getObject("id", UUID.class);
              UsuarioResumo u =
                  r.computeIfAbsent(
                      id,
                      k -> {
                        try {
                          return new UsuarioResumo(
                              k,
                              rs.getString("nome_exibicao"),
                              rs.getString("email"),
                              EnumSet.noneOf(Papel.class));
                        } catch (SQLException e) {
                          throw new IllegalStateException(e);
                        }
                      });
              String papel = rs.getString("papel");
              if (papel != null) {
                u.papeis().add(Papel.valueOf(papel));
              }
            });
    return List.copyOf(r.values());
  }

  @Override
  public Optional<UsuarioResumo> usuario(UUID id) {
    Optional<UsuarioResumo> u =
        jdbc.sql("SELECT id, nome_exibicao, email FROM usuario WHERE id = ?")
            .param(id)
            .query(
                (rs, n) ->
                    new UsuarioResumo(
                        rs.getObject("id", UUID.class),
                        rs.getString("nome_exibicao"),
                        rs.getString("email"),
                        EnumSet.noneOf(Papel.class)))
            .optional();
    u.ifPresent(
        x ->
            jdbc.sql("SELECT papel FROM perfil_papel WHERE usuario_id = ?")
                .param(id)
                .query(String.class)
                .list()
                .forEach(p -> x.papeis().add(Papel.valueOf(p))));
    return u;
  }

  @Override
  public Optional<SolicitacaoOrganizador> solicitacao(UUID usuarioId) {
    return jdbc.sql("SELECT * FROM organizador WHERE usuario_id = ?")
        .param(usuarioId)
        .query(this::mapear)
        .optional();
  }

  @Override
  public boolean salvar(SolicitacaoOrganizador s, Estado anterior) {
    if (anterior == null) {
      return jdbc.sql(
                  """
          INSERT INTO organizador (usuario_id, razao_social, documento_empresa, estado,
            decidido_por, motivo, atualizado_em) VALUES (?, ?, ?, ?, ?, ?, ?)
          ON CONFLICT (usuario_id) DO NOTHING""")
              .params(
                  s.usuarioId(),
                  s.razaoSocial(),
                  s.documento(),
                  s.estado().name(),
                  s.decididoPor(),
                  s.motivo(),
                  Timestamp.from(s.atualizadoEm()))
              .update()
          == 1;
    }
    return jdbc.sql(
                """
        UPDATE organizador SET razao_social = ?, documento_empresa = ?, estado = ?,
          decidido_por = ?, motivo = ?, atualizado_em = ?
        WHERE usuario_id = ? AND estado = ?""")
            .params(
                s.razaoSocial(),
                s.documento(),
                s.estado().name(),
                s.decididoPor(),
                s.motivo(),
                Timestamp.from(s.atualizadoEm()),
                s.usuarioId(),
                anterior.name())
            .update()
        == 1;
  }

  @Override
  public List<SolicitacaoOrganizador> solicitacoes(Estado estado) {
    if (estado == null) {
      return jdbc.sql("SELECT * FROM organizador ORDER BY atualizado_em DESC LIMIT 200")
          .query(this::mapear)
          .list();
    }
    return jdbc.sql("SELECT * FROM organizador WHERE estado = ? ORDER BY atualizado_em LIMIT 200")
        .param(estado.name())
        .query(this::mapear)
        .list();
  }

  @Override
  public void auditar(
      UUID usuarioId, String tipo, String resultado, String ip, String detalhe, Instant quando) {
    jdbc.sql(
            """
        INSERT INTO registro_auditoria (usuario_id, tipo, resultado, ip, detalhe, ocorrido_em)
        VALUES (?, ?, ?, ?, ?, ?)""")
        .params(
            usuarioId,
            tipo,
            resultado,
            ip,
            detalhe == null ? null : detalhe.substring(0, Math.min(1000, detalhe.length())),
            Timestamp.from(quando))
        .update();
  }

  @Override
  public List<Auditoria> auditoria(UUID usuarioId, String tipo, int pagina, int tamanho) {
    return jdbc.sql(
            """
        SELECT * FROM registro_auditoria
        WHERE (CAST(:u AS uuid) IS NULL OR usuario_id = :u)
          AND (CAST(:t AS text) IS NULL OR tipo = :t)
        ORDER BY id DESC LIMIT :lim OFFSET :off""")
        .param("u", usuarioId)
        .param("t", tipo)
        .param("lim", tamanho)
        .param("off", Math.max(0, pagina) * tamanho)
        .query(
            (rs, n) ->
                new Auditoria(
                    rs.getLong("id"),
                    rs.getObject("usuario_id", UUID.class),
                    rs.getString("tipo"),
                    rs.getString("resultado"),
                    rs.getString("ip"),
                    rs.getString("detalhe"),
                    rs.getTimestamp("ocorrido_em").toInstant()))
        .list();
  }

  private SolicitacaoOrganizador mapear(ResultSet rs, int n) throws SQLException {
    return new SolicitacaoOrganizador(
        rs.getObject("usuario_id", UUID.class),
        rs.getString("razao_social"),
        rs.getString("documento_empresa"),
        Estado.valueOf(rs.getString("estado")),
        rs.getObject("decidido_por", UUID.class),
        rs.getString("motivo"),
        rs.getTimestamp("atualizado_em").toInstant());
  }
}
