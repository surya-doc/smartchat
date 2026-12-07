package com.smartchat.smartchat.security.google;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads Google's signing keys (a JWK Set) and caches them for as long as Google's
 * Cache-Control header allows. Google rotates keys every few days; a token signed with a key we
 * haven't seen triggers one refresh (at most once a minute, so bad tokens can't flood Google).
 */
@Slf4j
@Component
public class GoogleJwksKeys implements GoogleSigningKeys {

    static final String CERTS_URL = "https://www.googleapis.com/oauth2/v3/certs";
    private static final Duration DEFAULT_CACHE = Duration.ofHours(1);
    private static final Duration MIN_REFRESH_INTERVAL = Duration.ofMinutes(1);
    private static final Pattern MAX_AGE = Pattern.compile("max-age=(\\d+)");

    private final RestClient restClient;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    private volatile Map<String, PublicKey> keys = Map.of();
    private volatile Instant expiresAt = Instant.EPOCH;
    private volatile Instant lastFetch = Instant.EPOCH;

    public GoogleJwksKeys(JsonMapper jsonMapper, Clock clock) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public Optional<PublicKey> find(String keyId) {
        if (keyId == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        boolean stale = now.isAfter(expiresAt);
        boolean unknown = !keys.containsKey(keyId);
        if ((stale || unknown) && now.isAfter(lastFetch.plus(MIN_REFRESH_INTERVAL))) {
            refresh(now);
        }
        return Optional.ofNullable(keys.get(keyId));
    }

    private synchronized void refresh(Instant now) {
        if (!now.isAfter(lastFetch.plus(MIN_REFRESH_INTERVAL))) {
            return; // another thread just refreshed
        }
        lastFetch = now;
        try {
            ResponseEntity<String> response = restClient.get().uri(CERTS_URL).retrieve().toEntity(String.class);
            keys = parse(response.getBody());
            expiresAt = now.plus(cacheDuration(response.getHeaders()));
        } catch (RestClientException | GeneralSecurityException | IllegalArgumentException e) {
            log.warn("Could not refresh Google's signing keys; keeping the {} cached ones", keys.size(), e);
        }
    }

    /** RSA public keys from a JWK Set: the modulus "n" and exponent "e" are base64url big-endian integers. */
    Map<String, PublicKey> parse(String jwks) throws GeneralSecurityException {
        JsonNode root = jsonMapper.readTree(jwks);
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        Map<String, PublicKey> parsed = new HashMap<>();
        for (JsonNode key : root.path("keys")) {
            if (!"RSA".equals(key.path("kty").asString()) || !key.hasNonNull("kid")) {
                continue;
            }
            BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(key.path("n").asString()));
            BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(key.path("e").asString()));
            parsed.put(key.path("kid").asString(), rsa.generatePublic(new RSAPublicKeySpec(modulus, exponent)));
        }
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("No RSA keys in Google's JWK Set");
        }
        return Map.copyOf(parsed);
    }

    static Duration cacheDuration(HttpHeaders headers) {
        String cacheControl = headers.getCacheControl();
        if (cacheControl != null) {
            Matcher matcher = MAX_AGE.matcher(cacheControl);
            if (matcher.find()) {
                return Duration.ofSeconds(Long.parseLong(matcher.group(1)));
            }
        }
        return DEFAULT_CACHE;
    }
}
