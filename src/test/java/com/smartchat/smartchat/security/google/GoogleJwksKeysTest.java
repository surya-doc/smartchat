package com.smartchat.smartchat.security.google;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GoogleJwksKeysTest {

    @Test
    void parsesRsaKeysFromAJwkSet() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        RSAPublicKey key = (RSAPublicKey) generator.generateKeyPair().getPublic();
        String jwks = """
                {"keys": [
                  {"kty": "RSA", "alg": "RS256", "use": "sig", "kid": "abc", "n": "%s", "e": "%s"},
                  {"kty": "EC", "kid": "ignored", "crv": "P-256", "x": "x", "y": "y"}
                ]}
                """.formatted(base64Url(key.getModulus()), base64Url(key.getPublicExponent()));

        Map<String, PublicKey> keys = new GoogleJwksKeys(JsonMapper.builder().build(), Clock.systemUTC()).parse(jwks);

        assertThat(keys).containsOnlyKeys("abc");
        assertThat(keys.get("abc")).isEqualTo(key);
    }

    @Test
    void cachesForTheMaxAgeGoogleSends() {
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("public, max-age=21600, must-revalidate, no-transform");
        assertThat(GoogleJwksKeys.cacheDuration(headers)).isEqualTo(Duration.ofHours(6));
        assertThat(GoogleJwksKeys.cacheDuration(new HttpHeaders())).isEqualTo(Duration.ofHours(1));
    }

    private static String base64Url(BigInteger value) {
        byte[] bytes = value.toByteArray();
        if (bytes[0] == 0) { // drop the sign byte, as JWKs do
            bytes = java.util.Arrays.copyOfRange(bytes, 1, bytes.length);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
