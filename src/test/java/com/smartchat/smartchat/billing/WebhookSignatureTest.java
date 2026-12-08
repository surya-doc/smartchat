package com.smartchat.smartchat.billing;

import com.smartchat.smartchat.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookSignatureTest {

    private static final String SECRET = "whsec_test_secret";
    private static final byte[] BODY = "{\"id\":\"evt_1\",\"type\":\"checkout.session.completed\"}".getBytes(StandardCharsets.UTF_8);
    private static final long NOW = 1_765_000_000L;

    @Test
    void acceptsASignatureMadeWithTheSameSecret() {
        String header = WebhookSignature.header(BODY, SECRET, NOW);
        assertThatCode(() -> WebhookSignature.verify(BODY, header, SECRET, NOW + 10, 300)).doesNotThrowAnyException();
    }

    @Test
    void usesStripesHeaderFormatAndIgnoresOtherSchemes() throws Exception {
        // Stripe: v1 = hex(HMAC-SHA256(key = whole secret, data = "<t>.<raw body>")), computed here independently.
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((NOW + ".").getBytes(StandardCharsets.US_ASCII));
        String expected = HexFormat.of().formatHex(mac.doFinal(BODY));

        assertThat(WebhookSignature.header(BODY, SECRET, NOW)).isEqualTo("t=" + NOW + ",v1=" + expected);
        assertThatCode(() -> WebhookSignature.verify(BODY, "t=" + NOW + ",v0=ignored,v1=" + expected, SECRET, NOW, 300))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsAChangedBodyOrAnotherSecret() {
        String header = WebhookSignature.header(BODY, SECRET, NOW);
        byte[] tampered = "{\"id\":\"evt_1\",\"type\":\"checkout.session.completed\",\"amount_total\":1}".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> WebhookSignature.verify(tampered, header, SECRET, NOW, 300)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> WebhookSignature.verify(BODY, header, "whsec_other", NOW, 300)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsReplaysOutsideTheTolerance() {
        String header = WebhookSignature.header(BODY, SECRET, NOW);
        assertThatThrownBy(() -> WebhookSignature.verify(BODY, header, SECRET, NOW + 301, 300)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsMissingOrMalformedHeaders() {
        for (String header : new String[]{null, "", "t=abc,v1=00", "v1=00", "t=" + NOW}) {
            assertThatThrownBy(() -> WebhookSignature.verify(BODY, header, SECRET, NOW, 300))
                    .as("header %s", header)
                    .isInstanceOf(BadRequestException.class);
        }
    }
}
