package top.egon.cola.tianshi.zongren.domain.policy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;

public final class PkcePolicy {

    private PkcePolicy() {
    }

    public static boolean isAllowedRedirectUri(String redirectUri, String configuredRedirectUris) {
        if (redirectUri == null || redirectUri.isBlank() || configuredRedirectUris == null || configuredRedirectUris.isBlank()) {
            return false;
        }
        final URI target;
        try {
            target = URI.create(redirectUri.trim());
        } catch (Exception ex) {
            return false;
        }
        if (target.getScheme() == null || target.getFragment() != null) {
            return false;
        }
        String normalizedTarget = redirectUri.trim();
        for (String rawRule : configuredRedirectUris.split(",")) {
            String rule = rawRule.trim();
            if (rule.isEmpty()) {
                continue;
            }
            if (matchesRedirectRule(target, normalizedTarget, rule)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesRedirectRule(URI target, String rawTarget, String rule) {
        String lowerRule = rule.toLowerCase(Locale.ROOT);
        if ("http://127.0.0.1".equals(lowerRule) || "http://localhost".equals(lowerRule)) {
            String expectedHost = lowerRule.substring("http://".length());
            return "http".equalsIgnoreCase(target.getScheme())
                    && expectedHost.equalsIgnoreCase(target.getHost());
        }
        if (rawTarget.equals(rule)) {
            return true;
        }
        if (rule.endsWith("/")) {
            return rawTarget.startsWith(rule);
        }
        return rawTarget.startsWith(rule + "/") || rawTarget.startsWith(rule + "?");
    }

    public static boolean verifyS256Challenge(String codeVerifier, String expectedChallenge) {
        if (codeVerifier == null || codeVerifier.length() < 43 || codeVerifier.length() > 128
                || expectedChallenge == null || expectedChallenge.isBlank()) {
            return false;
        }
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha256.digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            String computed = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
            return MessageDigest.isEqual(
                    computed.getBytes(StandardCharsets.US_ASCII),
                    expectedChallenge.trim().getBytes(StandardCharsets.US_ASCII)
            );
        } catch (Exception ex) {
            return false;
        }
    }
}
