package com.smartchat.smartchat.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthServiceUsernameTest {

    @Test
    void buildsAUsernameFromTheGoogleName() {
        assertThat(AuthService.baseUsername("Surya Dana", "surya@gmail.com")).isEqualTo("surya_dana");
        assertThat(AuthService.baseUsername("José  Ålvarez!", "j@x.com")).isEqualTo("jose_alvarez");
    }

    @Test
    void fallsBackToTheEmailOrToUser() {
        assertThat(AuthService.baseUsername(null, "surya.dana@gmail.com")).isEqualTo("surya.dana");
        assertThat(AuthService.baseUsername("सूर्य", "a@b.com")).isEqualTo("user");
        assertThat(AuthService.baseUsername("  ", "x@b.com")).isEqualTo("user");
    }

    @Test
    void leavesRoomForASuffix() {
        assertThat(AuthService.baseUsername("a".repeat(80), "a@b.com")).hasSize(30);
    }
}
