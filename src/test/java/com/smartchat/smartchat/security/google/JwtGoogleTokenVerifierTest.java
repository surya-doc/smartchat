package com.smartchat.smartchat.security.google;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.exception.ResourceNotFoundException;
import com.smartchat.smartchat.exception.UnauthorizedException;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Optional;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtGoogleTokenVerifierTest {

    private static final String CLIENT_ID = "123-abc.apps.googleusercontent.com";
    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
    private static final KeyPair GOOGLE_KEY = rsaKeyPair();
    private static final KeyPair ATTACKER_KEY = rsaKeyPair();

    /** Google's published keys, as far as this test is concerned: one key with id "kid-1". */
    private final GoogleSigningKeys keys = kid -> "kid-1".equals(kid) ? Optional.of(GOOGLE_KEY.getPublic()) : Optional.empty();
    private final JwtGoogleTokenVerifier verifier = verifier(CLIENT_ID);

    @Test
    void acceptsAValidGoogleToken() {
        GoogleIdentity identity = verifier.verify(token(builder -> builder));

        assertThat(identity.subject()).isEqualTo("110248495921238986420");
        assertThat(identity.email()).isEqualTo("surya@gmail.com");
        assertThat(identity.emailVerified()).isTrue();
        assertThat(identity.name()).isEqualTo("Surya Dana");
    }

    @Test
    void rejectsATokenIssuedToAnotherApp() {
        // A real Google token, but for a different OAuth client: it must not log in here.
        String foreign = Jwts.builder()
                .header().keyId("kid-1").and()
                .issuer("https://accounts.google.com")
                .audience().add("someone-elses-app.apps.googleusercontent.com").and()
                .subject("1").claim("email", "x@gmail.com").claim("email_verified", true)
                .issuedAt(Date.from(NOW)).expiration(Date.from(NOW.plus(Duration.ofHours(1))))
                .signWith(GOOGLE_KEY.getPrivate())
                .compact();

        assertThatThrownBy(() -> verifier.verify(foreign)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void rejectsTokensFromOtherIssuers() {
        assertThatThrownBy(() -> verifier.verify(token(builder -> builder.issuer("https://evil.example.com"))))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void rejectsExpiredTokens() {
        String expired = token(builder -> builder
                .issuedAt(Date.from(NOW.minus(Duration.ofHours(2))))
                .expiration(Date.from(NOW.minus(Duration.ofMinutes(5)))));
        assertThatThrownBy(() -> verifier.verify(expired)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void rejectsTokensNotSignedByGoogle() {
        String forged = Jwts.builder()
                .header().keyId("kid-1").and()  // claims to use Google's key...
                .issuer("https://accounts.google.com")
                .audience().add(CLIENT_ID).and()
                .subject("1").claim("email", "victim@gmail.com").claim("email_verified", true)
                .issuedAt(Date.from(NOW)).expiration(Date.from(NOW.plus(Duration.ofHours(1))))
                .signWith(ATTACKER_KEY.getPrivate()) // ...but is signed with another one
                .compact();

        assertThatThrownBy(() -> verifier.verify(forged)).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> verifier.verify(token(builder -> builder.header().keyId("unknown-kid").and())))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> verifier.verify("not.a.jwt")).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void rejectsUnsignedTokens() {
        String unsigned = Jwts.builder()
                .issuer("https://accounts.google.com")
                .audience().add(CLIENT_ID).and()
                .subject("1").claim("email", "victim@gmail.com")
                .expiration(Date.from(NOW.plus(Duration.ofHours(1))))
                .compact(); // "alg": "none"

        assertThatThrownBy(() -> verifier.verify(unsigned)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void reportsUnverifiedEmails() {
        GoogleIdentity identity = verifier.verify(token(builder -> builder.claim("email_verified", false)));
        assertThat(identity.emailVerified()).isFalse();
    }

    @Test
    void isOffWithoutAClientId() {
        assertThatThrownBy(() -> verifier("").verify(token(builder -> builder)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private static String token(UnaryOperator<JwtBuilder> customize) {
        JwtBuilder builder = Jwts.builder()
                .header().keyId("kid-1").and()
                .issuer("https://accounts.google.com")
                .audience().add(CLIENT_ID).and()
                .subject("110248495921238986420")
                .claim("email", "surya@gmail.com")
                .claim("email_verified", true)
                .claim("name", "Surya Dana")
                .issuedAt(Date.from(NOW))
                .expiration(Date.from(NOW.plus(Duration.ofHours(1))));
        return customize.apply(builder).signWith(GOOGLE_KEY.getPrivate()).compact();
    }

    private JwtGoogleTokenVerifier verifier(String clientId) {
        AppProperties properties = new AppProperties(null, null, null, null, null, null, null, null,
                new AppProperties.Google(clientId), null, null, null);
        return new JwtGoogleTokenVerifier(keys, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static KeyPair rsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
