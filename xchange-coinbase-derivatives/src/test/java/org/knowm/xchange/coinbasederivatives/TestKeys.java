package org.knowm.xchange.coinbasederivatives;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;

public final class TestKeys {
  private TestKeys() {}

  public static String newEcPrivateKeyPem() throws GeneralSecurityException {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    KeyPair keyPair = generator.generateKeyPair();
    String base64 =
        Base64.getMimeEncoder(64, new byte[] {'\n'})
            .encodeToString(keyPair.getPrivate().getEncoded());
    return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----";
  }

  /** A CDP Ed25519 key secret: base64 of the 32-byte seed followed by the 32-byte public key. */
  public static String newEd25519Secret() throws GeneralSecurityException {
    KeyPair keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    byte[] seed = keyPair.getPrivate().getEncoded();
    byte[] publicKey = keyPair.getPublic().getEncoded();
    byte[] secret = Arrays.copyOfRange(seed, seed.length - 32, seed.length + 32);
    System.arraycopy(publicKey, publicKey.length - 32, secret, 32, 32);
    return Base64.getEncoder().encodeToString(secret);
  }
}
