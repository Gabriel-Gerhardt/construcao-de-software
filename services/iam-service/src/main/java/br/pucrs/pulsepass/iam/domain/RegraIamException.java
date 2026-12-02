package br.pucrs.pulsepass.iam.domain;

/** Violação de regra de negócio do IAM, com código estável para a SPA. */
public class RegraIamException extends RuntimeException {

  private final String codigo;

  public RegraIamException(String codigo, String mensagem) {
    super(mensagem);
    this.codigo = codigo;
  }

  public String codigo() {
    return codigo;
  }
}
