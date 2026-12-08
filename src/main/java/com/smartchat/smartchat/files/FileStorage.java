package com.smartchat.smartchat.files;

import java.io.IOException;
import java.io.InputStream;

/**
 * Where uploaded bytes live. The rest of the app only knows storage keys, so moving from local
 * disk to object storage (S3, Cloudflare R2...) means adding one implementation of this interface.
 */
public interface FileStorage {

    /** Stores the stream under {@code key}, replacing nothing: keys are always new. */
    void write(String key, InputStream content) throws IOException;

    InputStream read(String key) throws IOException;

    /** Deleting a key that doesn't exist is not an error. */
    void delete(String key) throws IOException;
}
