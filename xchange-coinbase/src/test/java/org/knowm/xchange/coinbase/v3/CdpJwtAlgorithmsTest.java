package org.knowm.xchange.coinbase.v3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class CdpJwtAlgorithmsTest {

  @Test
  void ed25519SecretSignsEdDsaJwtsThatTheKeysPublicHalfVerifies() throws Exception {
    KeyPair keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();

    Algorithm algorithm = CdpJwtAlgorithms.fromSecret(" " + cdpEd25519Secret(keyPair) + "\n");
    String token = JWT.create().withKeyId("organizations/o/apiKeys/k").sign(algorithm);

    DecodedJWT decoded = JWT.decode(token);
    assertEquals("EdDSA", decoded.getAlgorithm());
    assertEquals("organizations/o/apiKeys/k", decoded.getKeyId());
    Signature verifier = Signature.getInstance("Ed25519");
    verifier.initVerify(keyPair.getPublic());
    verifier.update(
        (decoded.getHeader() + "." + decoded.getPayload()).getBytes(StandardCharsets.US_ASCII));
    assertTrue(verifier.verify(Base64.getUrlDecoder().decode(decoded.getSignature())));
    JWT.require(algorithm).build().verify(token);

    String tampered = token.substring(0, token.lastIndexOf('.')) + ".AAAA";
    assertThrows(
        SignatureVerificationException.class, () -> JWT.require(algorithm).build().verify(tampered));
  }

  @Test
  void ed25519SecretWhosePublicHalfBelongsToAnotherKeyIsRefused() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
    byte[] mixed =
        concat(lastBytes(generator.generateKeyPair().getPrivate().getEncoded()),
            lastBytes(generator.generateKeyPair().getPublic().getEncoded()));

    GeneralSecurityException refusal =
        assertThrows(
            GeneralSecurityException.class,
            () -> CdpJwtAlgorithms.fromSecret(Base64.getEncoder().encodeToString(mixed)));
    assertEquals(
        "Ed25519 key secret: the public key does not match the private seed",
        refusal.getMessage());
  }

  @Test
  void secretThatIsNeitherPemNorA64ByteBase64KeyIsRefused() {
    IllegalArgumentException notBase64 =
        assertThrows(IllegalArgumentException.class, () -> CdpJwtAlgorithms.fromSecret("not-a-key"));
    assertEquals(
        "Unrecognized CDP key secret: expected an EC private key PEM or a base64 Ed25519 key",
        notBase64.getMessage());

    IllegalArgumentException seedOnly =
        assertThrows(
            IllegalArgumentException.class,
            () -> CdpJwtAlgorithms.fromSecret(Base64.getEncoder().encodeToString(new byte[32])));
    assertEquals(
        "Unrecognized CDP key secret: a base64 Ed25519 key decodes to 64 bytes, not 32",
        seedOnly.getMessage());
  }

  @Test
  void ecPemWithEscapedLineBreaksSignsEs256() throws Exception {
    String escaped = CoinbaseV3DigestTestSupport.validEcPrivateKeyPem().replace("\n", "\\n");

    Algorithm algorithm = CdpJwtAlgorithms.fromSecret(escaped);

    assertEquals("ES256", algorithm.getName());
    JWT.require(algorithm).build().verify(JWT.create().sign(algorithm));
  }

  /** A CDP Ed25519 secret: base64 of the 32-byte private seed followed by the 32-byte public key. */
  static String cdpEd25519Secret(KeyPair keyPair) {
    return Base64.getEncoder()
        .encodeToString(
            concat(lastBytes(keyPair.getPrivate().getEncoded()),
                lastBytes(keyPair.getPublic().getEncoded())));
  }

  private static byte[] lastBytes(byte[] encoded) {
    return Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
  }

  private static byte[] concat(byte[] first, byte[] second) {
    byte[] result = Arrays.copyOf(first, first.length + second.length);
    System.arraycopy(second, 0, result, first.length, second.length);
    return result;
  }
}
