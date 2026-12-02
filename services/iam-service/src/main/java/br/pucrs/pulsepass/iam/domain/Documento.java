package br.pucrs.pulsepass.iam.domain;

/** Validação de CPF/CNPJ (dígitos verificadores) para a solicitação de organizador. */
public final class Documento {

  private Documento() {}

  /** Remove pontuação e valida CPF (11) ou CNPJ (14). */
  public static String normalizarCnpjOuCpf(String bruto) {
    String d = bruto == null ? "" : bruto.replaceAll("[^0-9]", "");
    boolean ok =
        switch (d.length()) {
          case 11 -> cpfValido(d);
          case 14 -> cnpjValido(d);
          default -> false;
        };
    if (!ok) {
      throw new RegraIamException("DOCUMENTO_INVALIDO", "CPF ou CNPJ inválido");
    }
    return d;
  }

  static boolean cpfValido(String c) {
    if (c.chars().distinct().count() == 1) {
      return false;
    }
    return dv(c, 9, 10) == c.charAt(9) - '0' && dv(c, 10, 11) == c.charAt(10) - '0';
  }

  private static int dv(String c, int n, int pesoInicial) {
    int soma = 0;
    for (int i = 0; i < n; i++) {
      soma += (c.charAt(i) - '0') * (pesoInicial - i);
    }
    int r = (soma * 10) % 11;
    return r == 10 ? 0 : r;
  }

  static boolean cnpjValido(String c) {
    if (c.chars().distinct().count() == 1) {
      return false;
    }
    int[] p1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    int[] p2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    return dvCnpj(c, p1) == c.charAt(12) - '0' && dvCnpj(c, p2) == c.charAt(13) - '0';
  }

  private static int dvCnpj(String c, int[] pesos) {
    int soma = 0;
    for (int i = 0; i < pesos.length; i++) {
      soma += (c.charAt(i) - '0') * pesos[i];
    }
    int r = soma % 11;
    return r < 2 ? 0 : 11 - r;
  }
}
