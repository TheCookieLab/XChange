package org.knowm.xchange.coinbase.v3;

import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.SignatureGenerationException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECNamedCurveParameterSpec;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;

/**
 * Builds the JWT signing algorithm for a Coinbase Developer Platform (CDP) API key secret.
 *
 * <p>CDP issues two kinds of key secret:
 *
 * <ul>
 *   <li>ECDSA keys: a P-256 private key PEM (SEC1 {@code EC PRIVATE KEY} or PKCS#8 {@code PRIVATE
 *       KEY}), signed as {@code ES256}. Escaped {@code \n} line breaks are accepted.
 *   <li>Ed25519 keys, the CDP default: base64 of 64 bytes, the 32-byte private seed followed by the
 *       32-byte public key, signed as {@code EdDSA}.
 * </ul>
 *
 * <p>Both the Advanced Trade REST/WebSocket digest ({@link CoinbaseV3Digest}) and the Coinbase
 * Derivatives exchange authenticate with these algorithms.
 */
public final class CdpJwtAlgorithms {

  private static final int ED25519_KEY_BYTES = 32;
  // DER prefixes that wrap a raw 32-byte Ed25519 seed (PKCS#8) or public key (X.509), RFC 8410.
  private static final byte[] ED25519_PKCS8_PREFIX =
      hex("302e020100300506032b657004220420");
  private static final byte[] ED25519_X509_PREFIX = hex("302a300506032b6570032100");

  static {
    if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
      Security.addProvider(new BouncyCastleProvider());
    }
  }

  private CdpJwtAlgorithms() {}

  /**
   * Returns the signing algorithm for a CDP key secret.
   *
   * @param secret ECDSA private key PEM or base64 Ed25519 key, as CDP issued it
   * @return {@code ES256} for an ECDSA key, {@code EdDSA} for an Ed25519 key
   * @throws IOException if the PEM cannot be read
   * @throws GeneralSecurityException if the key material is invalid
   * @throws IllegalArgumentException if the secret is neither form
   * @throws ClassCastException if the PEM holds a non-EC private key
   */
  public static Algorithm fromSecret(String secret) throws IOException, GeneralSecurityException {
    String trimmed = secret.strip();
    if (trimmed.contains("-----BEGIN")) {
      KeyPair keyPair = loadEcKeyPair(normalizePem(trimmed));
      return Algorithm.ECDSA256(
          (ECPublicKey) keyPair.getPublic(), (ECPrivateKey) keyPair.getPrivate());
    }
    return ed25519(trimmed);
  }

  private static Algorithm ed25519(String secret) throws GeneralSecurityException {
    byte[] key;
    try {
      key = Base64.getDecoder().decode(secret);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException(
          "Unrecognized CDP key secret: expected an EC private key PEM or a base64 Ed25519 key", e);
    }
    if (key.length != 2 * ED25519_KEY_BYTES) {
      throw new IllegalArgumentException(
          "Unrecognized CDP key secret: a base64 Ed25519 key decodes to 64 bytes, not "
              + key.length);
    }
    try {
      KeyFactory factory = KeyFactory.getInstance("Ed25519");
      PrivateKey privateKey =
          factory.generatePrivate(
              new PKCS8EncodedKeySpec(
                  concat(ED25519_PKCS8_PREFIX, Arrays.copyOfRange(key, 0, ED25519_KEY_BYTES))));
      PublicKey publicKey =
          factory.generatePublic(
              new X509EncodedKeySpec(
                  concat(
                      ED25519_X509_PREFIX,
                      Arrays.copyOfRange(key, ED25519_KEY_BYTES, key.length))));
      Ed25519Algorithm algorithm = new Ed25519Algorithm(privateKey, publicKey);
      algorithm.requireMatchingKeys();
      return algorithm;
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  private static String normalizePem(String pem) {
    return pem.replace("\\n", "\n")
        .replaceAll("-----BEGIN (.*) KEY-----\\s+", "-----BEGIN $1 KEY-----\n")
        .replaceAll("\\s+-----END (.*) KEY-----", "\n-----END $1 KEY-----");
  }

  private static KeyPair loadEcKeyPair(String pem) throws IOException, GeneralSecurityException {
    try (PEMParser parser = new PEMParser(new StringReader(pem))) {
      Object parsed = parser.readObject();
      JcaPEMKeyConverter converter =
          new JcaPEMKeyConverter().setProvider(BouncyCastleProvider.PROVIDER_NAME);
      if (parsed instanceof PEMKeyPair pemKeyPair) {
        return converter.getKeyPair(pemKeyPair);
      }
      if (!(parsed instanceof PrivateKeyInfo privateKeyInfo)) {
        throw new IllegalArgumentException(
            "Unknown PEM object: " + (parsed == null ? null : parsed.getClass()));
      }

      // A PKCS#8 key carries no public point: derive it on P-256.
      ECPrivateKey privateKey = (ECPrivateKey) converter.getPrivateKey(privateKeyInfo);
      ECNamedCurveParameterSpec curve = ECNamedCurveTable.getParameterSpec("P-256");
      org.bouncycastle.math.ec.ECPoint point = curve.getG().multiply(privateKey.getS()).normalize();
      java.security.spec.EllipticCurve jcaCurve =
          new java.security.spec.EllipticCurve(
              new ECFieldFp(curve.getCurve().getField().getCharacteristic()),
              curve.getCurve().getA().toBigInteger(),
              curve.getCurve().getB().toBigInteger(),
              curve.getSeed());
      java.security.spec.ECParameterSpec parameters =
          new java.security.spec.ECParameterSpec(
              jcaCurve,
              new java.security.spec.ECPoint(
                  curve.getG().getAffineXCoord().toBigInteger(),
                  curve.getG().getAffineYCoord().toBigInteger()),
              curve.getN(),
              curve.getH().intValue());
      ECPublicKey publicKey =
          (ECPublicKey)
              KeyFactory.getInstance("EC", BouncyCastleProvider.PROVIDER_NAME)
                  .generatePublic(
                      new java.security.spec.ECPublicKeySpec(
                          new java.security.spec.ECPoint(
                              point.getAffineXCoord().toBigInteger(),
                              point.getAffineYCoord().toBigInteger()),
                          parameters));
      return new KeyPair(publicKey, privateKey);
    }
  }

  private static byte[] concat(byte[] prefix, byte[] value) {
    byte[] result = Arrays.copyOf(prefix, prefix.length + value.length);
    System.arraycopy(value, 0, result, prefix.length, value.length);
    return result;
  }

  private static byte[] hex(String value) {
    byte[] result = new byte[value.length() / 2];
    for (int i = 0; i < result.length; i++) {
      result[i] = (byte) Integer.parseInt(value.substring(2 * i, 2 * i + 2), 16);
    }
    return result;
  }

  /** JWS {@code EdDSA} (RFC 8037) over Ed25519, which java-jwt does not provide. */
  private static final class Ed25519Algorithm extends Algorithm {

    private final PrivateKey privateKey;
    private final PublicKey publicKey;

    Ed25519Algorithm(PrivateKey privateKey, PublicKey publicKey) {
      super("EdDSA", "Ed25519");
      this.privateKey = privateKey;
      this.publicKey = publicKey;
    }

    /** CDP stores the public key beside the seed; a mismatch means a corrupted secret. */
    void requireMatchingKeys() throws GeneralSecurityException {
      byte[] probe = "cdp-ed25519-key-check".getBytes(StandardCharsets.US_ASCII);
      if (!verifies(probe, sign(probe))) {
        throw new GeneralSecurityException(
            "Ed25519 key secret: the public key does not match the private seed");
      }
    }

    @Override
    public void verify(DecodedJWT jwt) throws SignatureVerificationException {
      byte[] content =
          (jwt.getHeader() + "." + jwt.getPayload()).getBytes(StandardCharsets.US_ASCII);
      boolean valid;
      try {
        valid = verifies(content, Base64.getUrlDecoder().decode(jwt.getSignature()));
      } catch (GeneralSecurityException | IllegalArgumentException e) {
        throw new SignatureVerificationException(this, e);
      }
      if (!valid) {
        throw new SignatureVerificationException(this);
      }
    }

    @Override
    public byte[] sign(byte[] contentBytes) throws SignatureGenerationException {
      try {
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(contentBytes);
        return signer.sign();
      } catch (GeneralSecurityException e) {
        throw new SignatureGenerationException(this, e);
      }
    }

    private boolean verifies(byte[] content, byte[] signature) throws GeneralSecurityException {
      Signature verifier = Signature.getInstance("Ed25519");
      verifier.initVerify(publicKey);
      verifier.update(content);
      return verifier.verify(signature);
    }
  }
}
