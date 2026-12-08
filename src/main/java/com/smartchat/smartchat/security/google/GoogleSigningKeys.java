package com.smartchat.smartchat.security.google;

import java.security.PublicKey;
import java.util.Optional;

/** Google's current public keys for ID tokens, looked up by key id ("kid" in the token header). */
public interface GoogleSigningKeys {

    Optional<PublicKey> find(String keyId);
}
