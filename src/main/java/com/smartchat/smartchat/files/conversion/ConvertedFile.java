package com.smartchat.smartchat.files.conversion;

/**
 * The output of a conversion, ready to store as a new attachment.
 *
 * @param extension the file extension to use for the new file's name
 * @param width     image width, or null for non-images
 * @param height    image height, or null for non-images
 */
public record ConvertedFile(byte[] bytes, String contentType, String extension, Integer width, Integer height) {

    public static ConvertedFile of(byte[] bytes, String contentType, String extension) {
        return new ConvertedFile(bytes, contentType, extension, null, null);
    }
}
