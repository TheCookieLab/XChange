package org.knowm.xchange.coinbasederivatives.auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import org.knowm.xchange.coinbase.v3.CdpJwtAlgorithms;
import org.knowm.xchange.exceptions.ExchangeSecurityException;

/**
 * Creates short-lived CDP JWTs for a Starbase {@code public/auth} exchange, signed {@code ES256} for
 * an ECDSA key or {@code EdDSA} for an Ed25519 key.
 */
public final class CoinbaseDerivativesJwtGenerator {
  public static final int JWT_LIFETIME_SECONDS = 120;

  private final String keyName;
  private final Algorithm algorithm;
  private final Clock clock;
  private final SecureRandom random;

  /**
   * Creates a generator from a Coinbase CDP key name and key secret.
   *
   * @param keyName CDP API key resource name
   * @param privateKeyPem P-256 private key in PKCS#8 or SEC1 PEM form, or a base64 Ed25519 key
   */
  public CoinbaseDerivativesJwtGenerator(String keyName, String privateKeyPem) {
    this(keyName, privateKeyPem, Clock.systemUTC(), new SecureRandom());
  }

  CoinbaseDerivativesJwtGenerator(
      String keyName, String privateKeyPem, Clock clock, SecureRandom random) {
    if (keyName == null || keyName.isBlank() || privateKeyPem == null || privateKeyPem.isBlank()) {
      throw new ExchangeSecurityException("Coinbase CDP credentials must not be empty");
    }
    try {
      algorithm = CdpJwtAlgorithms.fromSecret(privateKeyPem);
    } catch (IOException
        | GeneralSecurityException
        | IllegalArgumentException
        | ClassCastException e) {
      throw new ExchangeSecurityException("Invalid Coinbase CDP private key", e);
    }
    this.keyName = keyName;
    this.clock = clock;
    this.random = random;
  }

  /** Returns a new JWT. JWT values must never be logged or reused across auth exchanges. */
  public String generate() {
    Instant now = clock.instant();
    return JWT.create()
        .withKeyId(keyName)
        .withIssuer("cdp")
        .withSubject(keyName)
        .withNotBefore(Date.from(now))
        .withExpiresAt(Date.from(now.plusSeconds(JWT_LIFETIME_SECONDS)))
        .withHeader(Collections.singletonMap("nonce", randomHex(16)))
        .sign(algorithm);
  }

  private String randomHex(int bytes) {
    byte[] buffer = new byte[bytes];
    random.nextBytes(buffer);
    StringBuilder result = new StringBuilder(bytes * 2);
    for (byte value : buffer) {
      result.append(String.format("%02x", value));
    }
    return result.toString();
  }
}
