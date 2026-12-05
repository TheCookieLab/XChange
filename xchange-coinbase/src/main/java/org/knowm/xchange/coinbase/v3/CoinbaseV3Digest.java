package org.knowm.xchange.coinbase.v3;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import org.knowm.xchange.service.BaseParamsDigest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import si.mazi.rescu.RestInvocation;

/**
 * <p>Generates signed JWT tokens for authenticating requests to the Coinbase Advanced Trading API.
 * This class handles key initialization, JWT generation, and Bearer token construction for REST
 * API requests.</p>
 *
 * <p>Accepts both kinds of Coinbase Developer Platform key secret: an ECDSA P-256 private key PEM
 * (signed as {@code ES256}) and a base64 Ed25519 key (signed as {@code EdDSA}); see
 * {@link CdpJwtAlgorithms}.</p>
 *
 * @since 1.0
 */

public class CoinbaseV3Digest extends BaseParamsDigest {

  private static final Logger LOG = LoggerFactory.getLogger(CoinbaseV3Digest.class);
  private static final SecureRandom RNG = new SecureRandom();

  private final String keyName;
  private final Algorithm alg;

  /**
   * <p>Initializes a new digest instance with the provided API key name and secret key.</p>
   *
   * @param keyName   API key name (identifies the key in Coinbase API)
   * @param secretKey ECDSA P-256 private key PEM or base64 Ed25519 key
   * @throws IOException If key parsing fails
   * @throws GeneralSecurityException If key derivation or provider initialization fails
   * @see #createInstance(String, String)
   */

  private CoinbaseV3Digest(String keyName, String secretKey)
      throws IOException, GeneralSecurityException {
    super(secretKey, HMAC_SHA_256);

    this.alg = CdpJwtAlgorithms.fromSecret(secretKey);
    this.keyName = keyName;
  }

  /**
   * Creates a new instance of CoinbaseV3Digest.
   *
   * @param keyName   API key name
   * @param secretKey ECDSA P-256 private key PEM or base64 Ed25519 key
   * @return Initialized digest instance
   * @throws IllegalStateException If key parsing fails or provider initialization fails
   */

  public static CoinbaseV3Digest createInstance(String keyName, String secretKey) {
    if (keyName == null || secretKey == null) {
      LOG.warn("Missing api and/or secret key");
      return null;
    }
    try {
      return new CoinbaseV3Digest(keyName, secretKey);
    } catch (IOException
        | GeneralSecurityException
        | IllegalArgumentException
        | ClassCastException e) {
      throw new IllegalStateException("Failed to initialize CoinbaseV3Digest", e);
    }
  }

  /**
   * Generates a random hexadecimal string for use as a nonce in JWT headers.
   *
   * @param bytes Number of bytes to generate (1 byte = 2 hex characters)
   * @return Random hexadecimal string of length 2 * bytes
   */

  private static String randomHex(int bytes) {
    byte[] buf = new byte[bytes];
    RNG.nextBytes(buf);
    StringBuilder sb = new StringBuilder(bytes * 2);
    for (byte b : buf) {
      sb.append(String.format("%02x", b));
    }
    return sb.toString();
  }

  /**
   * <p>Generates a JWT token for Coinbase Advanced Trading API authentication, signed
   * {@code ES256} or {@code EdDSA} to match the key.</p>
   *
   * <p>Includes the following claims:</p>
   * <ul>
   *   <li>{@code kid}: API key name</li>
   *   <li>{@code iss}: "cdp" (issuer)</li>
   *   <li>{@code sub}: API key name</li>
   *   <li>{@code nbf}: Not before timestamp (current time)</li>
   *   <li>{@code exp}: Expiration timestamp (2 minutes from now)</li>
   *   <li>{@code uri}: Concatenation of HTTP method and URI path</li>
   *   <li>{@code nonce}: Random 16-byte hex value</li>
   * </ul>
   *
   * @param method HTTP method (e.g., "GET", "POST")
   * @param uri    Host/path combination (e.g., "api.coinbase.com/v3/brokerage/orders")
   * @return Signed JWT string
   */

  /**
   * JWT token expiration time in seconds (2 minutes).
   * This is the recommended expiry time for Coinbase Advanced Trade API JWT tokens.
   */
  public static final int JWT_EXPIRY_SECONDS = 120;

  private String generateJWT(String method, String uri) {
    return generateJwtInternal(method + " " + uri);
  }

  /**
   * Generates a JWT token for Coinbase Advanced Trade WebSocket authentication, signed to match
   * the key, without an {@code uri} claim.
   *
   * @return Signed JWT string suitable for WebSocket authentication payloads
   */
  public String generateWebsocketJwt() {
    return generateJwtInternal(null);
  }

  private String generateJwtInternal(String uriClaim) {
    long now = Instant.now().getEpochSecond();
    Date nbf = Date.from(Instant.ofEpochSecond(now));
    Date exp = Date.from(Instant.ofEpochSecond(now + JWT_EXPIRY_SECONDS));

    com.auth0.jwt.JWTCreator.Builder builder =
        JWT.create()
            .withKeyId(keyName)
            .withIssuer("cdp")
            .withSubject(keyName)
            .withNotBefore(nbf)
            .withExpiresAt(exp)
            .withHeader(Collections.singletonMap("nonce", randomHex(16)));

    if (uriClaim != null) {
      builder.withClaim("uri", uriClaim);
    }

    return builder.sign(alg);
  }

  /**
   * <p>Generates the Bearer authentication header for REST API requests.</p>
   *
   * <p>Constructs a JWT token containing the request method and path, then formats it as a Bearer
   * token:</p>
   * <pre>"Bearer " + JWT_TOKEN</pre>
   *
   * @param restInvocation Rescu {@link RestInvocation} object containing request metadata
   * @return Bearer token string for authentication header
   */

  @Override
  public String digestParams(RestInvocation restInvocation) {
    String hostAndPath =
        restInvocation.getBaseUrl().replaceFirst("^https?://", "") + restInvocation.getPath();
    return "Bearer " + generateJWT(restInvocation.getHttpMethod(), hostAndPath);
  }
}
