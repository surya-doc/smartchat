package com.smartchat.smartchat.security.google;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.exception.UnauthorizedException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.ProtectedHeader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.security.Key;
import java.time.Clock;
import java.util.Date;
import java.util.Set;

/**
 * Verifies Google ID tokens the way Google documents it
 * (developers.google.com/identity/gsi/web/guides/verify-google-id-token):
 * <ol>
 *   <li>RS256 signature made with one of Google's published keys (looked up by "kid"),</li>
 *   <li>"aud" is this app's OAuth client id, so a token issued to another app is rejected,</li>
 *   <li>"iss" is Google,</li>
 *   <li>"exp" hasn't passed (one minute of clock skew allowed).</li>
 * </ol>
 * The token is never sent back to Google; checking it locally with the cached keys is enough.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtGoogleTokenVerifier implements GoogleTokenVerifier {

    private static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");
    private static final String FAILED = "Google sign-in failed. Please try again.";

    private final GoogleSigningKeys signingKeys;
    private final AppProperties properties;
    private final Clock clock;

    @Override
    public GoogleIdentity verify(String idToken) {
        AppProperties.Google google = properties.google();
        if (!google.enabled()) {
            throw new ResourceNotFoundException("Google sign-in is not enabled on this server.");
        }

        Claims claims;
        try {
            claims = Jwts.parser()
                    // Only Google's RSA public keys verify: a token signed with anything else (including
                    // "alg": "none" or an HMAC "signed" with a public key) can't find a usable key.
                    .keyLocator(header -> locateKey(header))
                    .requireAudience(google.clientId())
                    .clockSkewSeconds(60)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(idToken)
                    .getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("Rejected Google ID token: {}", e.getMessage());
            throw new UnauthorizedException(FAILED);
        }

        if (!ISSUERS.contains(claims.getIssuer()) || !StringUtils.hasText(claims.getSubject())) {
            throw new UnauthorizedException(FAILED);
        }
        String email = claims.get("email", String.class);
        if (!StringUtils.hasText(email)) {
            throw new UnauthorizedException("Your Google account didn't share an email address.");
        }
        Object verified = claims.get("email_verified"); // a boolean, or "true" in some older tokens
        return new GoogleIdentity(claims.getSubject(), email,
                Boolean.TRUE.equals(verified) || "true".equals(verified),
                claims.get("name", String.class));
    }

    private Key locateKey(io.jsonwebtoken.Header header) {
        if (!(header instanceof ProtectedHeader protectedHeader)) {
            throw new JwtException("Unsigned token");
        }
        return signingKeys.find(protectedHeader.getKeyId())
                .orElseThrow(() -> new JwtException("Unknown signing key"));
    }
}
