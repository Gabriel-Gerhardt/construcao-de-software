package br.pucrs.pulsepass.iam.domain;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cifra AES-256-GCM do refresh token do Keycloak guardado no Redis (ADR-004, item 2). Formato:
 * base64(iv[12] || ciphertext+tag). O {@code sessaoId} entra como dado associado (AAD): um valor
 * copiado para outra chave não decifra.
 */
public final class CifraSessao {

  private static final int IV = 12;
  private static final int TAG_BITS = 128;

  private final SecretKeySpec chave;
  private final SecureRandom aleatorio = new SecureRandom();

  public CifraSessao(byte[] chave) {
    if (chave == null || chave.length != 32) {
      throw new IllegalArgumentException("A chave AES deve ter 32 bytes");
    }
    this.chave = new SecretKeySpec(chave.clone(), "AES");
  }

  public String cifrar(String texto, String sessaoId) {
    try {
      byte[] iv = new byte[IV];
      aleatorio.nextBytes(iv);
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, iv));
      c.updateAAD(sessaoId.getBytes(StandardCharsets.UTF_8));
      byte[] ct = c.doFinal(texto.getBytes(StandardCharsets.UTF_8));
      byte[] saida = new byte[IV + ct.length];
      System.arraycopy(iv, 0, saida, 0, IV);
      System.arraycopy(ct, 0, saida, IV, ct.length);
      return Base64.getEncoder().encodeToString(saida);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Falha ao cifrar sessão", e);
    }
  }

  /**
   * Decifra.
   *
   * @throws IllegalArgumentException se o valor foi adulterado ou pertence a outra sessão
   */
  public String decifrar(String cifrado, String sessaoId) {
    try {
      byte[] tudo = Base64.getDecoder().decode(cifrado);
      if (tudo.length <= IV) {
        throw new IllegalArgumentException("Valor cifrado curto demais");
      }
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.DECRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, tudo, 0, IV));
      c.updateAAD(sessaoId.getBytes(StandardCharsets.UTF_8));
      return new String(c.doFinal(tudo, IV, tudo.length - IV), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException e) {
      throw new IllegalArgumentException("Sessão adulterada ou de outra chave", e);
    }
  }

  /** Identificador de sessão opaco: 256 bits aleatórios em base64url. */
  public static String novoIdentificador(SecureRandom r) {
    byte[] b = new byte[32];
    r.nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }
}
