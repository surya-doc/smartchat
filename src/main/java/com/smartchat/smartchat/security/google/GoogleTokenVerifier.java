package com.smartchat.smartchat.security.google;

/** Checks a Google ID token (the "credential" the Google sign-in button returns). */
public interface GoogleTokenVerifier {

    /** @throws com.smartchat.smartchat.exception.UnauthorizedException if the token isn't valid for this app */
    GoogleIdentity verify(String idToken);
}
