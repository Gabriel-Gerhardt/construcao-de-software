package br.pucrs.pulsepass.inventory.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Lote de um setor: preço, quantidade e janela de vendas (US10, US13). Um assento recebe o preço do
 * lote ativo do seu setor no instante da reserva (documento 2, "Lote × assento").
 *
 * @param id identificador
 * @param setorId setor ao qual o lote pertence
 * @param nome nome (ex.: "1º lote")
 * @param precoCentavos preço em centavos (BRL)
 * @param quantidade unidades à venda
 * @param reservados unidades em reservas ativas
 * @param vendidos unidades vendidas
 * @param vendeDe início da janela
 * @param vendeAte fim da janela
 * @param encerrado encerrado manualmente pelo organizador
 */
public record Lote(
    UUID id,
    UUID setorId,
    String nome,
    long precoCentavos,
    int quantidade,
    int reservados,
    int vendidos,
    Instant vendeDe,
    Instant vendeAte,
    boolean encerrado) {

  public Lote {
    if (nome == null || nome.isBlank()) {
      throw new IllegalArgumentException("nome do lote é obrigatório");
    }
    if (precoCentavos <= 0) {
      throw new IllegalArgumentException("preço deve ser positivo");
    }
    if (quantidade <= 0) {
      throw new IllegalArgumentException("quantidade deve ser positiva");
    }
    if (vendeDe == null || vendeAte == null || !vendeDe.isBefore(vendeAte)) {
      throw new IllegalArgumentException("janela de vendas inválida");
    }
  }

  /** Valida o lote contra o evento: a janela não pode terminar depois do início (US10). */
  public static Lote novo(
      UUID id,
      UUID setorId,
      String nome,
      long precoCentavos,
      int quantidade,
      Instant vendeDe,
      Instant vendeAte,
      Instant inicioEvento) {
    if (vendeAte != null && inicioEvento != null && vendeAte.isAfter(inicioEvento)) {
      throw new RegraVioladaException(
          "JANELA_APOS_EVENTO", "A janela de vendas deve terminar antes do início do evento");
    }
    return new Lote(id, setorId, nome, precoCentavos, quantidade, 0, 0, vendeDe, vendeAte, false);
  }

  /** Lote aceita novas reservas neste instante? */
  public boolean ativoEm(Instant agora) {
    return !encerrado && !agora.isBefore(vendeDe) && agora.isBefore(vendeAte) && restantes() > 0;
  }

  public int restantes() {
    return Math.max(0, quantidade - reservados - vendidos);
  }

  public boolean comporta(int n) {
    return reservados + vendidos + n <= quantidade;
  }
}
