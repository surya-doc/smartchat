package com.smartchat.smartchat.api;

import com.smartchat.smartchat.IntegrationTestBase;
import com.smartchat.smartchat.repository.UserRepository;
import com.smartchat.smartchat.service.PresenceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserApiTests extends IntegrationTestBase {

    @Autowired
    private PresenceService presenceService;

    @Autowired
    private UserRepository userRepository;

    @Test
    void meReturnsTheCurrentUser() throws Exception {
        TestUser user = registerUser();

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(user.username()))
                .andExpect(jsonPath("$.email").value(user.email()))
                .andExpect(jsonPath("$.tier").value("FREE"))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void onlineListFollowsWebSocketSessions() throws Exception {
        TestUser user = registerUser();
        String sessionId = UUID.randomUUID().toString();

        presenceService.sessionOpened(sessionId, user.email());
        mockMvc.perform(get("/api/users/online").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItem(user.username())));

        presenceService.sessionClosed(sessionId);
        mockMvc.perform(get("/api/users/online").header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(jsonPath("$", not(hasItem(user.username()))));
    }

    @Test
    void searchFindsOtherUsersByNameWithoutRevealingEmails() throws Exception {
        TestUser me = registerUser();
        TestUser other = registerUser();
        String fragment = other.username().substring(5).toUpperCase(); // e.g. "user_ab12cd34" -> "AB12CD34"

        mockMvc.perform(get("/api/users/search").param("q", fragment).header(HttpHeaders.AUTHORIZATION, me.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value(other.username()))
                .andExpect(jsonPath("$[0].id").isNumber())
                .andExpect(jsonPath("$[0].email").doesNotExist());

        mockMvc.perform(get("/api/users/search").param("q", me.username()).header(HttpHeaders.AUTHORIZATION, me.bearer()))
                .andExpect(jsonPath("$[*].username", not(hasItem(me.username()))));
    }

    @Test
    void anotherUsersPublicProfileByIdHasNoEmail() throws Exception {
        TestUser me = registerUser();
        TestUser other = registerUser();
        long otherId = userRepository.findByEmail(other.email()).orElseThrow().getId();

        mockMvc.perform(get("/api/users/{id}", otherId).header(HttpHeaders.AUTHORIZATION, me.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(other.username()))
                .andExpect(jsonPath("$.email").doesNotExist());

        mockMvc.perform(get("/api/users/{id}", 999_999_999).header(HttpHeaders.AUTHORIZATION, me.bearer()))
                .andExpect(status().isNotFound());
    }
}
