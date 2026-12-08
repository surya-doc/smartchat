package com.smartchat.smartchat.files;

import com.smartchat.smartchat.config.AppProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

/**
 * Builds and checks signed download URLs: {@code /api/files/{id}?expires=...&signature=...}.
 *
 * <p>An {@code <img src>} can't send our JWT header, so instead the API hands out URLs that carry
 * their own proof: an HMAC of the file id and an expiry time. Only someone allowed to see the file
 * (a member of the room, a participant of the DM) is ever given its URL, and a changed id or
 * expiry breaks the signature. This is the same idea as S3 pre-signed URLs.
 *
 * <p>Expiry times are rounded to the next {@code ttl} boundary plus one {@code ttl}, so every URL
 * signed within the same hour is identical. The browser can then cache images across page loads,
 * and each URL still stays valid for between 1 and 2 hours.
 */
@Component
public class FileUrlSigner {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;
    private final long ttlSeconds;
    private final Clock clock;

    public FileUrlSigner(AppProperties properties, Clock clock) {
        String signingSecret = properties.files().signingSecret();
        if (signingSecret == null || signingSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.files.signing-secret must be at least 32 bytes");
        }
        this.secret = signingSecret.getBytes(StandardCharsets.UTF_8);
        Duration ttl = properties.files().urlTtl();
        this.ttlSeconds = Math.max(60, ttl.toSeconds());
        this.clock = clock;
    }

    /** A relative URL; the frontend puts its API base in front of it. */
    public String signedUrl(long fileId) {
        long now = clock.instant().getEpochSecond();
        long expires = (now / ttlSeconds + 2) * ttlSeconds;
        return "/api/files/" + fileId + "?expires=" + expires + "&signature=" + sign(fileId, expires);
    }

    public boolean isValid(long fileId, long expires, String signature) {
        if (signature == null || expires <= clock.instant().getEpochSecond()) {
            return false;
        }
        // Constant-time comparison: a normal equals() returns sooner the earlier the first wrong
        // character is, which leaks how much of a guessed signature was right.
        return MessageDigest.isEqual(
                sign(fileId, expires).getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII));
    }

    private String sign(long fileId, long expires) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            byte[] digest = mac.doFinal((fileId + "." + expires).getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }
}
