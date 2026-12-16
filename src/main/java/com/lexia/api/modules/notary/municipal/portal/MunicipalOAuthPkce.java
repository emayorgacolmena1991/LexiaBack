package com.lexia.api.modules.notary.municipal.portal;

import com.lexia.api.modules.notary.municipal.MunicipalPortalConfig;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

final class MunicipalOAuthPkce {

  private static final SecureRandom RANDOM = new SecureRandom();

  private MunicipalOAuthPkce() {}

  record AuthorizeRequest(String url, String codeVerifier, String state) {}

  static AuthorizeRequest buildAuthorize(MunicipalPortalConfig config) {
    String verifier = randomVerifier();
    String challenge = base64UrlSha256(verifier.getBytes(StandardCharsets.US_ASCII));
    String state = UUID.randomUUID().toString();
    String nonce = UUID.randomUUID().toString();
    String authority = config.b2cAuthorityHost();
    String base =
        authority
            + "/oauth2/v2.0/authorize?client_id="
            + enc(config.getOauthClientId())
            + "&response_type=code%20id_token&redirect_uri="
            + enc(config.getOauthRedirectUri())
            + "&response_mode=fragment&scope="
            + enc(config.getOauthScope())
            + "&state="
            + enc(state)
            + "&nonce="
            + enc(nonce)
            + "&code_challenge="
            + enc(challenge)
            + "&code_challenge_method=S256";
    return new AuthorizeRequest(base, verifier, state);
  }

  static String hashUrl(String appBaseUrl, String hashPath) {
    String base = appBaseUrl == null ? "" : appBaseUrl.trim();
    if (base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }
    String hash = hashPath == null || hashPath.isBlank() ? "" : hashPath.trim();
    if (!hash.startsWith("#")) {
      hash = "#" + hash;
    }
    return base + "/" + hash;
  }

  private static String randomVerifier() {
    byte[] buf = new byte[32];
    RANDOM.nextBytes(buf);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
  }

  private static String base64UrlSha256(byte[] input) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(input));
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String enc(String value) {
    return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
  }
}