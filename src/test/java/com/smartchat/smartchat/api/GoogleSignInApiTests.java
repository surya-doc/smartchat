package com.smartchat.smartchat.api;

import com.jayway.jsonpath.JsonPath;
import com.smartchat.smartchat.IntegrationTestBase;
import com.smartchat.smartchat.exception.UnauthorizedException;
import com.smartchat.smartchat.security.google.GoogleIdentity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The Google token check itself is unit-tested in JwtGoogleTokenVerifierTest; here it is stubbed. */
class GoogleSignInApiTests extends IntegrationTestBase {

    @Test
    void theLoginPageLearnsTheClientIdFromTheServer() throws Exception {
        mockMvc.perform(get("/api/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.googleClientId").value("test-client-id.apps.googleusercontent.com"));
    }

    @Test
    void firstGoogleSignInCreatesTheAccountAndLaterOnesReuseIt() throws Exception {
        String subject = "google-" + UUID.randomUUID();
        String email = "g_" + UUID.randomUUID().toString().substring(0, 8) + "@gmail.com";
        given(googleTokenVerifier.verify("token-1")).willReturn(new GoogleIdentity(subject, email, true, "Priya Sharma"));
        given(googleTokenVerifier.verify("token-2")).willReturn(new GoogleIdentity(subject, email, true, "Priya Sharma"));

        String first = mockMvc.perform(googleLogin("token-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.tier").value("FREE"))
                .andReturn().getResponse().getContentAsString();
        String username = JsonPath.read(first, "$.username");
        assertThat(username).startsWith("priya_sharma");

        String token = JsonPath.read(first, "$.token");
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.googleLinked").value(true))
                .andExpect(jsonPath("$.hasPassword").value(false));

        mockMvc.perform(googleLogin("token-2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username));
    }

    @Test
    void anExistingPasswordAccountIsNotTakenOver() throws Exception {
        TestUser existing = registerUser();
        given(googleTokenVerifier.verify("token")).willReturn(
                new GoogleIdentity("google-" + UUID.randomUUID(), existing.email(), true, "Someone"));

        mockMvc.perform(googleLogin("token"))
                .andExpect(status().isConflict());
    }

    @Test
    void unverifiedEmailsAndInvalidTokensAreRejected() throws Exception {
        given(googleTokenVerifier.verify("unverified")).willReturn(
                new GoogleIdentity("google-" + UUID.randomUUID(), "u_" + UUID.randomUUID() + "@example.com", false, "U"));
        given(googleTokenVerifier.verify("forged")).willThrow(new UnauthorizedException("Google sign-in failed. Please try again."));

        mockMvc.perform(googleLogin("unverified")).andExpect(status().isUnauthorized());
        mockMvc.perform(googleLogin("forged"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Google sign-in failed. Please try again."));
        mockMvc.perform(googleLogin("")).andExpect(status().isBadRequest());
    }

    @Test
    void aGoogleOnlyAccountHasNoPasswordToGuess() throws Exception {
        String email = "g_" + UUID.randomUUID().toString().substring(0, 8) + "@gmail.com";
        given(googleTokenVerifier.verify("token")).willReturn(new GoogleIdentity("google-" + UUID.randomUUID(), email, true, null));
        mockMvc.perform(googleLogin("token")).andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"anything\"}".formatted(email)))
                .andExpect(status().isUnauthorized());
    }

    private static MockHttpServletRequestBuilder googleLogin(String credential) {
        return post("/api/auth/google")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"credential\": \"%s\"}".formatted(credential));
    }
}
