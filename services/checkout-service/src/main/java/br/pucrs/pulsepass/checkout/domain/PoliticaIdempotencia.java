package br.pucrs.pulsepass.checkout.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * Regras da Idempotency-Key (RNF05, US22, documento 1, seção 1.5.4). Domínio puro: decide o que
 * fazer com uma requisição a partir do registro já existente para a mesma chave.
 */
public final class PoliticaIdempotencia {

  /** Retenção do registro. */
  public static final Duration RETENCAO = Duration.ofHours(24);

  /** Após este tempo em andamento, considera-se que o processo caiu. */
  public static final Duration ABANDONO = Duration.ofSeconds(30);

  private PoliticaIdempotencia() {}

  /** Estado do registro gravado. */
  public enum EstadoRegistro {
    EM_ANDAMENTO,
    CONCLUIDA
  }

  /** Registro existente para a chave. */
  public record Registro(String hash, EstadoRegistro estado, Instant criadoEm, Instant expiraEm) {}

  /** O que fazer com a requisição. */
  public enum Decisao {
    /** Chave nova (ou registro vencido): processar. */
    PROCESSAR,
    /** Mesma chave e mesmo corpo, concluída: devolver a resposta guardada. */
    REPETIR_RESPOSTA,
    /** Mesma chave e mesmo corpo, ainda em processamento: 409 + Retry-After. */
    EM_PROCESSAMENTO,
    /** Mesma chave com corpo diferente: 422. */
    CORPO_DIFERENTE,
    /** Em andamento há mais de 30 s: reprocessar com base no estado atual da FSM. */
    RETOMAR
  }

  public static Decisao decidir(Registro existente, String hashAtual, Instant agora) {
    if (hashAtual == null || hashAtual.isBlank()) {
      throw new IllegalArgumentException("hash da requisição é obrigatório");
    }
    if (existente == null || !agora.isBefore(existente.expiraEm())) {
      return Decisao.PROCESSAR;
    }
    if (!existente.hash().equals(hashAtual)) {
      return Decisao.CORPO_DIFERENTE;
    }
    if (existente.estado() == EstadoRegistro.CONCLUIDA) {
      return Decisao.REPETIR_RESPOSTA;
    }
    if (!agora.isBefore(existente.criadoEm().plus(ABANDONO))) {
      return Decisao.RETOMAR;
    }
    return Decisao.EM_PROCESSAMENTO;
  }

  /** Só respostas que não são erro de infraestrutura (5xx) ficam guardadas para replay. */
  public static boolean guardarResposta(int statusHttp) {
    return statusHttp < 500;
  }

  /** Valida o formato da chave: 8 a 128 caracteres visíveis. */
  public static boolean chaveValida(String chave) {
    return chave != null
        && chave.length() >= 8
        && chave.length() <= 128
        && chave.chars().allMatch(c -> c > 32 && c < 127);
  }
}
