package org.knowm.xchange.coinbase.v3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.Test;

public class CoinbaseV3DigestTest {

  @Test
  public void createInstanceWrapsUnrecognizedSecretAsIllegalState() {
    IllegalStateException exception =
        assertThrows(
            IllegalStateException.class,
            () -> CoinbaseV3Digest.createInstance("test-api-key", "test-secret-key"));

    assertEquals(IllegalArgumentException.class, exception.getCause().getClass());
    assertEquals(
        "Unrecognized CDP key secret: expected an EC private key PEM or a base64 Ed25519 key",
        exception.getCause().getMessage());
  }

  @Test
  public void ed25519KeySignsWebsocketJwtWithEdDsa() throws Exception {
    String secret =
        CdpJwtAlgorithmsTest.cdpEd25519Secret(
            KeyPairGenerator.getInstance("Ed25519").generateKeyPair());

    DecodedJWT jwt =
        JWT.decode(
            CoinbaseV3Digest.createInstance("organizations/o/apiKeys/k", secret)
                .generateWebsocketJwt());

    assertEquals("EdDSA", jwt.getAlgorithm());
    assertEquals("organizations/o/apiKeys/k", jwt.getKeyId());
    assertEquals("cdp", jwt.getIssuer());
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
}
