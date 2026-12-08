package com.smartchat.smartchat.security.google;

/**
 * Who a verified Google ID token belongs to.
 *
 * @param subject Google's stable, never-reused account id ("sub"); emails can change, this can't
 */
public record GoogleIdentity(String subject, String email, boolean emailVerified, String name) {
}
