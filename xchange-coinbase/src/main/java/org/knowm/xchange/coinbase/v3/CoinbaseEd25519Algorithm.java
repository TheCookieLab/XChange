package org.knowm.xchange.coinbase.v3;

import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.SignatureGenerationException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * EdDSA (Ed25519) JWT algorithm for Coinbase CDP Ed25519 API keys.
 *
 * <p>java-jwt has no EdDSA support, so this signs with the JDK's built-in Ed25519 provider. A
 * CDP Ed25519 secret is base64 of 64 bytes: the 32-byte private seed followed by the 32-byte
 * public key. A bare 32-byte seed is accepted too.</p>
 */
final class CoinbaseEd25519Algorithm extends Algorithm {

  static final int SEED_LENGTH = 32;
  static final int CDP_SECRET_LENGTH = 64;
  private static final String JCA_NAME = "Ed25519";

  /** PKCS#8 DER prefix for an Ed25519 private key (RFC 8410); the 32-byte seed follows. */
  private static final byte[] PKCS8_PREFIX = {
    0x30, 0x2e, 0x02, 0x01, 0x00, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x04, 0x22, 0x04, 0x20
  };

  /** X.509 DER prefix for an Ed25519 public key (RFC 8410); the 32-byte key follows. */
  private static final byte[] X509_PREFIX = {
    0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
  };

  private final PrivateKey privateKey;
  private final PublicKey publicKey;

  private CoinbaseEd25519Algorithm(PrivateKey privateKey, PublicKey publicKey) {
    super("EdDSA", JCA_NAME);
    this.privateKey = privateKey;
    this.publicKey = publicKey;
  }

  /**
   * Builds the algorithm from a decoded CDP secret (64 bytes seed + public key, or a 32-byte seed).
   *
   * @throws GeneralSecurityException if the key material is rejected or, for a 64-byte secret,
   *     its public half does not match the seed
   */
  static CoinbaseEd25519Algorithm fromCdpSecret(byte[] secret) throws GeneralSecurityException {
    if (secret.length != SEED_LENGTH && secret.length != CDP_SECRET_LENGTH) {
      throw new GeneralSecurityException(
          "Ed25519 secret must be 32 or 64 bytes, got " + secret.length);
    }
    byte[] seed = Arrays.copyOfRange(secret, 0, SEED_LENGTH);
    KeyFactory keyFactory = KeyFactory.getInstance(JCA_NAME);
    PrivateKey privateKey =
        keyFactory.generatePrivate(new PKCS8EncodedKeySpec(concat(PKCS8_PREFIX, seed)));

    PublicKey publicKey = null;
    if (secret.length == CDP_SECRET_LENGTH) {
      byte[] rawPublic = Arrays.copyOfRange(secret, SEED_LENGTH, CDP_SECRET_LENGTH);
      publicKey =
          keyFactory.generatePublic(new X509EncodedKeySpec(concat(X509_PREFIX, rawPublic)));
      CoinbaseEd25519Algorithm candidate = new CoinbaseEd25519Algorithm(privateKey, publicKey);
      byte[] probe = "coinbase-ed25519-key-check".getBytes(StandardCharsets.US_ASCII);
      if (!candidate.verifySignature(probe, candidate.signContent(probe))) {
        throw new GeneralSecurityException("Ed25519 secret public key does not match its seed");
      }
      return candidate;
    }
    return new CoinbaseEd25519Algorithm(privateKey, publicKey);
  }

  @Override
  public void verify(DecodedJWT jwt) throws SignatureVerificationException {
    if (publicKey == null) {
      throw new SignatureVerificationException(this);
    }
    byte[] content =
        (jwt.getHeader() + "." + jwt.getPayload()).getBytes(StandardCharsets.US_ASCII);
    byte[] signature = Base64.getUrlDecoder().decode(jwt.getSignature());
    try {
      if (!verifySignature(content, signature)) {
        throw new SignatureVerificationException(this);
      }
    } catch (GeneralSecurityException e) {
      throw new SignatureVerificationException(this, e);
    }
  }

  @Override
  public byte[] sign(byte[] headerBytes, byte[] payloadBytes) {
    byte[] dot = {'.'};
    return sign(concat(concat(headerBytes, dot), payloadBytes));
  }

  @Override
  @Deprecated
  public byte[] sign(byte[] contentBytes) {
    try {
      return signContent(contentBytes);
    } catch (GeneralSecurityException e) {
      throw new SignatureGenerationException(this, e);
    }
  }

  private byte[] signContent(byte[] content) throws GeneralSecurityException {
    Signature signer = Signature.getInstance(JCA_NAME);
    signer.initSign(privateKey);
    signer.update(content);
    return signer.sign();
  }

  private boolean verifySignature(byte[] content, byte[] signature)
      throws GeneralSecurityException {
    Signature verifier = Signature.getInstance(JCA_NAME);
    verifier.initVerify(publicKey);
    verifier.update(content);
    return verifier.verify(signature);
  }

  private static byte[] concat(byte[] first, byte[] second) {
    byte[] out = Arrays.copyOf(first, first.length + second.length);
    System.arraycopy(second, 0, out, first.length, second.length);
    return out;
  }
}
