package br.pucrs.pulsepass.checkout.adapters.out.persistence;

import br.pucrs.pulsepass.checkout.application.port.Portas.IdempotenciaRepositorio;
import br.pucrs.pulsepass.checkout.application.port.Portas.RespostaGuardada;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.EstadoRegistro;
import br.pucrs.pulsepass.checkout.domain.PoliticaIdempotencia.Registro;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Registros de Idempotency-Key (tabela {@code idempotencia}). Cada operação é autocommit. */
@Repository
public class JdbcIdempotenciaRepositorio implements IdempotenciaRepositorio {

  private final JdbcClient jdbc;

  public JdbcIdempotenciaRepositorio(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean reservarChave(
      UUID usuario, String escopo, String chave, String hash, Instant expira) {
    return jdbc.sql(
                """
        INSERT INTO idempotencia (usuario_id, escopo, chave, hash_requisicao, estado, expira_em)
        VALUES (:u, :e, :k, :h, 'EM_ANDAMENTO', :x)
        ON CONFLICT DO NOTHING
        """)
            .param("u", usuario)
            .param("e", escopo)
            .param("k", chave)
            .param("h", hash)
            .param("x", Timestamp.from(expira))
            .update()
        == 1;
  }

  @Override
  public Optional<Registro> buscar(UUID usuario, String escopo, String chave) {
    return jdbc.sql(
            "SELECT hash_requisicao, estado, criado_em, expira_em FROM idempotencia "
                + "WHERE usuario_id = :u AND escopo = :e AND chave = :k")
        .param("u", usuario)
        .param("e", escopo)
        .param("k", chave)
        .query(
            (rs, i) ->
                new Registro(
                    rs.getString("hash_requisicao"),
                    EstadoRegistro.valueOf(rs.getString("estado")),
                    rs.getTimestamp("criado_em").toInstant(),
                    rs.getTimestamp("expira_em").toInstant()))
        .optional();
  }

  @Override
  public Optional<RespostaGuardada> resposta(UUID usuario, String escopo, String chave) {
    return jdbc.sql(
            "SELECT status_http, corpo_resposta FROM idempotencia "
                + "WHERE usuario_id = :u AND escopo = :e AND chave = :k AND estado = 'CONCLUIDA'")
        .param("u", usuario)
        .param("e", escopo)
        .param("k", chave)
        .query(
            (rs, i) ->
                new RespostaGuardada(rs.getInt("status_http"), rs.getString("corpo_resposta")))
        .optional();
  }

  @Override
  public void concluir(UUID usuario, String escopo, String chave, int status, String corpo) {
    jdbc.sql(
            """
        UPDATE idempotencia SET estado = 'CONCLUIDA', status_http = :s, corpo_resposta = :c
        WHERE usuario_id = :u AND escopo = :e AND chave = :k
        """)
        .param("s", status)
        .param("c", corpo)
        .param("u", usuario)
        .param("e", escopo)
        .param("k", chave)
        .update();
  }

  @Override
  public void remover(UUID usuario, String escopo, String chave) {
    jdbc.sql("DELETE FROM idempotencia WHERE usuario_id = :u AND escopo = :e AND chave = :k")
        .param("u", usuario)
        .param("e", escopo)
        .param("k", chave)
        .update();
  }

  @Override
  public int limparExpirados() {
    return jdbc.sql("DELETE FROM idempotencia WHERE expira_em < now()").update();
  }
}
