package com.smartchat.smartchat.files;

import com.smartchat.smartchat.config.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileUrlSignerTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:20:00Z");
    private static final Pattern URL = Pattern.compile("/api/files/(\\d+)\\?(.*)");

    private final FileUrlSigner signer = signer("a-test-secret-that-is-long-enough-123456", NOW);

    @Test
    void aSignedUrlIsValidForItsOwnFileOnly() {
        Map<String, String> query = query(signer.signedUrl(42));
        long expires = Long.parseLong(query.get("expires"));

        assertThat(signer.isValid(42, expires, query.get("signature"))).isTrue();
        assertThat(signer.isValid(43, expires, query.get("signature"))).isFalse();        // another file
        assertThat(signer.isValid(42, expires + 3600, query.get("signature"))).isFalse(); // stretched expiry
        assertThat(signer.isValid(42, expires, "forged")).isFalse();
        assertThat(signer.isValid(42, expires, null)).isFalse();
    }

    @Test
    void urlsStayTheSameWithinAnHourSoBrowsersCanCacheThem() {
        String early = signer("a-test-secret-that-is-long-enough-123456", Instant.parse("2026-12-06T10:00:01Z")).signedUrl(7);
        String late = signer("a-test-secret-that-is-long-enough-123456", Instant.parse("2026-12-06T10:59:59Z")).signedUrl(7);
        assertThat(early).isEqualTo(late);

        long expires = Long.parseLong(query(early).get("expires"));
        assertThat(Instant.ofEpochSecond(expires)).isEqualTo(Instant.parse("2026-12-06T12:00:00Z"));
    }

    @Test
    void expiredUrlsAndOtherSecretsAreRejected() {
        Map<String, String> query = query(signer.signedUrl(42));
        long expires = Long.parseLong(query.get("expires"));

        FileUrlSigner later = signer("a-test-secret-that-is-long-enough-123456", Instant.ofEpochSecond(expires + 1));
        assertThat(later.isValid(42, expires, query.get("signature"))).isFalse();

        FileUrlSigner otherSecret = signer("another-secret-that-is-long-enough-12345", NOW);
        assertThat(otherSecret.isValid(42, expires, query.get("signature"))).isFalse();
    }

    @Test
    void refusesAShortSecret() {
        assertThatThrownBy(() -> signer("too-short", NOW)).isInstanceOf(IllegalStateException.class);
    }

    private static Map<String, String> query(String url) {
        Matcher matcher = URL.matcher(url);
        assertThat(matcher.matches()).isTrue();
        return Stream.of(matcher.group(2).split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(pair -> pair[0], pair -> pair[1]));
    }

    private static FileUrlSigner signer(String secret, Instant now) {
        AppProperties.Files files = new AppProperties.Files("unused", secret, Duration.ofHours(1),
                DataSize.ofMegabytes(5), DataSize.ofMegabytes(25), DataSize.ofMegabytes(5), Duration.ofHours(24), 3_600_000);
        AppProperties properties = new AppProperties(null, null, null, null, null, null, null, files, null, null, null, null);
        return new FileUrlSigner(properties, Clock.fixed(now, ZoneOffset.UTC));
    }
}
