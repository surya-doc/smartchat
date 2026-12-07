package com.smartchat.smartchat.dto;

/**
 * Which sign-in options the server offers, so the frontend needs no rebuild to turn Google on.
 *
 * @param googleClientId the OAuth client id for Google's sign-in button, or null when it's off
 */
public record AuthProvidersResponse(String googleClientId) {
}
