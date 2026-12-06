package com.smartchat.smartchat.dto;

/** Public view of another user: no email, nothing private. */
public record UserSummary(Long id, String username) {
}
