package br.pucrs.pulsepass.inventory.domain;

/** Violação de regra de negócio do Inventário, com código estável para a API. */
public class RegraVioladaException extends RuntimeException {

  private final String codigo;

  public RegraVioladaException(String codigo, String mensagem) {
    super(mensagem);
    this.codigo = codigo;
  }

  public String codigo() {
    return codigo;
  }
}
