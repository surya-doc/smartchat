package com.smartchat.smartchat.api;

import com.jayway.jsonpath.JsonPath;
import com.smartchat.smartchat.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProfileApiTests extends IntegrationTestBase {

    @Test
    void meDescribesTheAccount() throws Exception {
        TestUser user = registerUser();

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasPassword").value(true))
                .andExpect(jsonPath("$.googleLinked").value(false))
                .andExpect(jsonPath("$.avatarUrl").value(nullValue()))
                .andExpect(jsonPath("$.uploadLimitBytes").value(1024 * 1024)) // free limit in application-test.yml
                .andExpect(jsonPath("$.createdAt").exists());
    }

    @Test
    void bioIsSavedAndShownOnThePublicProfile() throws Exception {
        TestUser user = registerUser();
        TestUser viewer = registerUser();

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bio\": \"  Full stack dev. Java + Angular.  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bio").value("Full stack dev. Java + Angular."));

        mockMvc.perform(get("/api/users/{id}", userId(user)).header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(user.username()))
                .andExpect(jsonPath("$.bio").value("Full stack dev. Java + Angular."))
                .andExpect(jsonPath("$.premium").value(false))
                .andExpect(jsonPath("$.email").doesNotExist());

        // An empty bio removes it.
        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bio\": \"\"}"))
                .andExpect(jsonPath("$.bio").value(nullValue()));
    }

    @Test
    void bioHasALengthLimit() throws Exception {
        TestUser user = registerUser();

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bio\": \"%s\"}".formatted("x".repeat(161))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.bio").exists());
    }

    @Test
    void avatarIsResizedAndServedThroughASignedUrl() throws Exception {
        TestUser user = registerUser();

        String avatarUrl = JsonPath.read(uploadAvatar(user, png(900, 600)).getResponse().getContentAsString(), "$.avatarUrl");
        assertThat(avatarUrl).startsWith("/api/files/").contains("signature=");

        // No Authorization header: the signature is the permission, so <img src> works.
        MvcResult image = mockMvc.perform(get(avatarUrl))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("inline")))
                .andReturn();
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(image.getResponse().getContentAsByteArray()));
        assertThat(decoded.getWidth()).isEqualTo(256);
        assertThat(decoded.getHeight()).isEqualTo(256);

        // Others see the avatar on the public profile too.
        TestUser viewer = registerUser();
        mockMvc.perform(get("/api/users/{id}", userId(user)).header(HttpHeaders.AUTHORIZATION, viewer.bearer()))
                .andExpect(jsonPath("$.avatarUrl").value(startsWith("/api/files/")));

        mockMvc.perform(delete("/api/users/me/avatar").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(nullValue()));
    }

    @Test
    void avatarMustBeARealImage() throws Exception {
        TestUser user = registerUser();
        MockMultipartFile fake = new MockMultipartFile("file", "me.png", "image/png",
                "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes());

        mockMvc.perform(multipart("/api/users/me/avatar").file(fake).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void avatarHasASizeLimit() throws Exception {
        TestUser user = registerUser();
        byte[] big = new byte[1024 * 1024 + 1]; // 1 byte over the test limit
        big[0] = (byte) 0x89;

        mockMvc.perform(multipart("/api/users/me/avatar")
                        .file(new MockMultipartFile("file", "big.png", "image/png", big))
                        .header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isContentTooLarge());
    }

    @Test
    void tamperedOrExpiredFileLinksAreRefused() throws Exception {
        TestUser user = registerUser();
        String avatarUrl = JsonPath.read(uploadAvatar(user, png(50, 50)).getResponse().getContentAsString(), "$.avatarUrl");
        long fileId = Long.parseLong(avatarUrl.substring("/api/files/".length(), avatarUrl.indexOf('?')));
        String signature = avatarUrl.substring(avatarUrl.indexOf("signature=") + "signature=".length());

        mockMvc.perform(get("/api/files/{id}", fileId + 1).param("expires", expiresOf(avatarUrl)).param("signature", signature))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/files/{id}", fileId).param("expires", "1").param("signature", signature))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/files/{id}", fileId))
                .andExpect(status().isBadRequest());
    }

    private MvcResult uploadAvatar(TestUser user, byte[] image) throws Exception {
        return mockMvc.perform(multipart("/api/users/me/avatar")
                        .file(new MockMultipartFile("file", "me.png", "image/png", image))
                        .header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk())
                .andReturn();
    }

    private static String expiresOf(String url) {
        int start = url.indexOf("expires=") + "expires=".length();
        return url.substring(start, url.indexOf('&', start));
    }

    static byte[] png(int width, int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
}
