package br.pucrs.pulsepass.ticket.domain;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.EdECPrivateKeySpec;
import java.security.spec.NamedParameterSpec;
import java.time.Instant;
import java.util.UUID;

/**
 * Assina e verifica QR Codes com Ed25519 (JDK puro). A chave privada é derivada de uma semente de 32
 * bytes que fica só no Ticket Service (variável de ambiente ou arquivo no volume, nunca no Git).
 */
public final class AssinadorEd25519 {

  private final PrivateKey privada;
  private final PublicKey publica;

  private AssinadorEd25519(PrivateKey privada, PublicKey publica) {
    this.privada = privada;
    this.publica = publica;
  }

  /** Cria o assinador a partir da semente de 32 bytes. */
  public static AssinadorEd25519 deSemente(byte[] semente) {
    if (semente == null || semente.length != 32) {
      throw new IllegalArgumentException("A semente Ed25519 deve ter 32 bytes");
    }
    try {
      KeyFactory kf = KeyFactory.getInstance("Ed25519");
      PrivateKey priv = kf.generatePrivate(
          new EdECPrivateKeySpec(NamedParameterSpec.ED25519, semente));
      // Deriva a chave pública assinando com um gerador determinístico a partir da mesma semente.
      KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
      kpg.initialize(NamedParameterSpec.ED25519, new SementeFixa(semente));
      KeyPair par = kpg.generateKeyPair();
      return new AssinadorEd25519(priv, par.getPublic());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Ed25519 indisponível", e);
    }
  }

  public QrIngresso assinar(UUID ingressoId, UUID eventoId, Instant emitidoEm) {
    try {
      Signature s = Signature.getInstance("Ed25519");
      s.initSign(privada);
      s.update(QrIngresso.mensagem(ingressoId, eventoId, emitidoEm));
      return new QrIngresso(ingressoId, eventoId, emitidoEm, s.sign());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Falha ao assinar QR", e);
    }
  }

  public boolean verificar(QrIngresso qr) {
    try {
      Signature s = Signature.getInstance("Ed25519");
      s.initVerify(publica);
      s.update(qr.mensagem());
      return s.verify(qr.assinatura());
    } catch (GeneralSecurityException | RuntimeException e) {
      return false;
    }
  }

  /** {@link java.security.SecureRandom} que devolve a semente: torna o par determinístico. */
  private static final class SementeFixa extends java.security.SecureRandom {
    private static final long serialVersionUID = 1L;
    private final byte[] semente;

    SementeFixa(byte[] semente) {
      this.semente = semente.clone();
    }

    @Override
    public void nextBytes(byte[] bytes) {
      System.arraycopy(semente, 0, bytes, 0, Math.min(bytes.length, semente.length));
    }
  }
}
