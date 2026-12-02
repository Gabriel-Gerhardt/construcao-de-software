package br.pucrs.pulsepass.commons.web;

/**
 * Erro de negócio com status HTTP e código estável (ex.: {@code ASSENTO_INDISPONIVEL}). O código é
 * o que a SPA usa para mostrar a mensagem certa (RNF42).
 */
public class ApiException extends RuntimeException {

  private final int status;
  private final String codigo;

  public ApiException(int status, String codigo, String mensagem) {
    super(mensagem);
    this.status = status;
    this.codigo = codigo;
  }

  public int status() {
    return status;
  }

  public String codigo() {
    return codigo;
  }

  public static ApiException naoEncontrado(String oque) {
    return new ApiException(404, "NAO_ENCONTRADO", oque + " não encontrado");
  }

  public static ApiException proibido(String motivo) {
    return new ApiException(403, "PROIBIDO", motivo);
  }

  public static ApiException conflito(String codigo, String mensagem) {
    return new ApiException(409, codigo, mensagem);
  }

  public static ApiException invalido(String codigo, String mensagem) {
    return new ApiException(422, codigo, mensagem);
  }

  public static ApiException requisicaoInvalida(String codigo, String mensagem) {
    return new ApiException(400, codigo, mensagem);
  }
}
