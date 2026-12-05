package org.knowm.xchange.coinbase.v3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.util.Arrays;

import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.Test;

public class CoinbaseV3DigestTest {

  @Test
  public void createInstanceWrapsInvalidPemAsIllegalState() {
    IllegalStateException exception =
        assertThrows(
            IllegalStateException.class,
            () -> CoinbaseV3Digest.createInstance("test-api-key", "test-secret-key"));

    assertEquals(IllegalArgumentException.class, exception.getCause().getClass());
    assertEquals("Unknown PEM object: null", exception.getCause().getMessage());
  }

  @Test
  public void createInstanceWrapsNonEcPemAsIllegalState() throws Exception {
    IllegalStateException exception =
        assertThrows(
            IllegalStateException.class,
            () -> CoinbaseV3Digest.createInstance("test-api-key", generateRsaPrivateKeyPem()));

    assertEquals(ClassCastException.class, exception.getCause().getClass());
  }

  private static String generateRsaPrivateKeyPem() throws GeneralSecurityException {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(1024);
    byte[] der = generator.generateKeyPair().getPrivate().getEncoded();
    String body = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der);
    return "-----BEGIN PRIVATE KEY-----\n" + body + "\n-----END PRIVATE KEY-----";
  }

  @Test
  public void ecdsaPemKeySignsEs256() throws Exception {
    CoinbaseV3Digest digest =
        CoinbaseV3Digest.createInstance(
            "organizations/o/apiKeys/k", CoinbaseV3DigestTestSupport.validEcPrivateKeyPem());

    DecodedJWT jwt = JWT.decode(digest.generateWebsocketJwt());

    assertEquals("ES256", jwt.getAlgorithm());
    assertEquals("organizations/o/apiKeys/k", jwt.getKeyId());
  }

  @Test
  public void ed25519CdpSecretSignsVerifiableEdDsaJwt() throws Exception {
    KeyPair keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    String secret = Base64.getEncoder().encodeToString(cdpSecret(keyPair));
    assertEquals(88, secret.length());

    CoinbaseV3Digest digest = CoinbaseV3Digest.createInstance("ed-key-id", secret);
    DecodedJWT jwt = JWT.decode(digest.generateWebsocketJwt());

    assertEquals("EdDSA", jwt.getAlgorithm());
    assertEquals("JWT", jwt.getType());
    assertEquals("ed-key-id", jwt.getKeyId());
    assertEquals("ed-key-id", jwt.getSubject());
    assertEquals("cdp", jwt.getIssuer());
    assertEquals(32, jwt.getHeaderClaim("nonce").asString().length());

    Signature verifier = Signature.getInstance("Ed25519");
    verifier.initVerify(keyPair.getPublic());
    verifier.update((jwt.getHeader() + "." + jwt.getPayload()).getBytes(StandardCharsets.US_ASCII));
    assertTrue(verifier.verify(Base64.getUrlDecoder().decode(jwt.getSignature())));
  }

  @Test
  public void ed25519SecretWithEscapedNewlineAndWhitespaceIsAccepted() throws Exception {
    KeyPair keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    String secret = Base64.getEncoder().encodeToString(cdpSecret(keyPair));

    CoinbaseV3Digest digest =
        CoinbaseV3Digest.createInstance("k", "  " + secret.substring(0, 40) + "\\n"
            + secret.substring(40) + "\n");

    assertEquals("EdDSA", JWT.decode(digest.generateWebsocketJwt()).getAlgorithm());
  }

  @Test
  public void ed25519SecretWithMismatchedPublicKeyIsRejected() throws Exception {
    byte[] secret = cdpSecret(KeyPairGenerator.getInstance("Ed25519").generateKeyPair());
    byte[] other = cdpSecret(KeyPairGenerator.getInstance("Ed25519").generateKeyPair());
    System.arraycopy(other, 32, secret, 32, 32);

    IllegalStateException exception =
        assertThrows(
            IllegalStateException.class,
            () -> CoinbaseV3Digest.createInstance("k", Base64.getEncoder().encodeToString(secret)));

    assertEquals(GeneralSecurityException.class, exception.getCause().getClass());
  }

  /** Builds a CDP-style Ed25519 secret: 32-byte seed followed by the 32-byte public key. */
  private static byte[] cdpSecret(KeyPair keyPair) {
    byte[] pkcs8 = keyPair.getPrivate().getEncoded();
    byte[] x509 = keyPair.getPublic().getEncoded();
    byte[] secret = Arrays.copyOfRange(pkcs8, pkcs8.length - 32, pkcs8.length + 32);
    System.arraycopy(x509, x509.length - 32, secret, 32, 32);
    return secret;
  }
}
