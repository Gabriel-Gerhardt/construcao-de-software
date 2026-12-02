package br.pucrs.pulsepass.ticket.domain;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Conteúdo do QR Code do ingresso (RNF22, invariante I10): {@code
 * PP1.<ingressoId>.<eventoId>.<emitidoEmMillis>.<assinaturaBase64Url>}. A assinatura Ed25519 cobre
 * a versão, o ingresso, o evento e o carimbo de tempo da emissão.
 *
 * @param ingressoId ingresso
 * @param eventoId evento
 * @param emitidoEm carimbo de tempo da emissão
 * @param assinatura assinatura Ed25519 (bytes)
 */
public record QrIngresso(UUID ingressoId, UUID eventoId, Instant emitidoEm, byte[] assinatura) {

  static final String VERSAO = "PP1";

  /** Bytes assinados. */
  public static byte[] mensagem(UUID ingressoId, UUID eventoId, Instant emitidoEm) {
    return (VERSAO + "|" + ingressoId + "|" + eventoId + "|" + emitidoEm.toEpochMilli())
        .getBytes(StandardCharsets.UTF_8);
  }

  public byte[] mensagem() {
    return mensagem(ingressoId, eventoId, emitidoEm);
  }

  /** Texto codificado no QR. */
  public String conteudo() {
    return VERSAO
        + "."
        + ingressoId
        + "."
        + eventoId
        + "."
        + emitidoEm.toEpochMilli()
        + "."
        + Base64.getUrlEncoder().withoutPadding().encodeToString(assinatura);
  }

  /**
   * Lê o texto do QR.
   *
   * @throws IllegalArgumentException se o formato for inválido (ingresso inválido)
   */
  public static QrIngresso ler(String texto) {
    if (texto == null) {
      throw new IllegalArgumentException("QR vazio");
    }
    String[] p = texto.trim().split("\\.");
    if (p.length != 5 || !VERSAO.equals(p[0])) {
      throw new IllegalArgumentException("Formato de QR desconhecido");
    }
    try {
      return new QrIngresso(
          UUID.fromString(p[1]),
          UUID.fromString(p[2]),
          Instant.ofEpochMilli(Long.parseLong(p[3])),
          Base64.getUrlDecoder().decode(p[4]));
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("QR malformado", e);
    }
  }
}
