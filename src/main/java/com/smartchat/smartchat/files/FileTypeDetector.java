package com.smartchat.smartchat.files;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Works out what a file really is from its first bytes ("magic numbers"), instead of trusting the
 * Content-Type header or the file name the browser sent. Both are chosen by the client, so an
 * HTML page renamed to "cat.png" would otherwise be served back as an image.
 *
 * <p>Only an allowlist of types is accepted. Anything that can run in a browser (HTML, SVG, JS)
 * is never on it.
 */
public final class FileTypeDetector {

    /** How many leading bytes {@link #detect} needs. Text files are checked over this many bytes. */
    public static final int HEADER_SIZE = 8192;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] GIF87 = "GIF87a".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] GIF89 = "GIF89a".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] RIFF = "RIFF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] WEBP = "WEBP".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ZIP = {'P', 'K', 0x03, 0x04};

    /** Office documents are ZIP files inside; the extension tells which kind. */
    private static final Map<String, DetectedType> ZIP_BASED = Map.of(
            "docx", new DetectedType("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"),
            "xlsx", new DetectedType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
            "pptx", new DetectedType("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx"));

    /** Plain text has no magic number: these extensions are accepted if the bytes are valid UTF-8 text. */
    private static final Map<String, String> TEXT = Map.of(
            "txt", "text/plain",
            "md", "text/markdown",
            "csv", "text/csv",
            "log", "text/plain",
            "json", "application/json");

    public static final String ALLOWED_DESCRIPTION =
            "images (PNG, JPG, GIF, WebP), PDF, Word, Excel, PowerPoint, ZIP and text files";

    private FileTypeDetector() {
    }

    /** The detected type, or empty when the file isn't one of the allowed types. */
    public static Optional<DetectedType> detect(byte[] header, String filename) {
        if (startsWith(header, PNG)) {
            return Optional.of(new DetectedType("image/png", "png"));
        }
        if (startsWith(header, JPEG)) {
            return Optional.of(new DetectedType("image/jpeg", "jpg"));
        }
        if (startsWith(header, GIF87) || startsWith(header, GIF89)) {
            return Optional.of(new DetectedType("image/gif", "gif"));
        }
        if (startsWith(header, RIFF) && header.length >= 12 && Arrays.equals(header, 8, 12, WEBP, 0, 4)) {
            return Optional.of(new DetectedType("image/webp", "webp"));
        }
        if (startsWith(header, PDF)) {
            return Optional.of(new DetectedType("application/pdf", "pdf"));
        }

        String extension = extensionOf(filename);
        if (startsWith(header, ZIP)) {
            return Optional.of(ZIP_BASED.getOrDefault(extension, new DetectedType("application/zip", "zip")));
        }
        if (TEXT.containsKey(extension) && isText(header)) {
            return Optional.of(new DetectedType(TEXT.get(extension), extension));
        }
        return Optional.empty();
    }

    static String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Valid UTF-8 with no NUL bytes. A full header may stop in the middle of a multi-byte
     * character, so then the last (possibly cut) character is left out of the check.
     */
    static boolean isText(byte[] bytes) {
        for (byte b : bytes) {
            if (b == 0) {
                return false;
            }
        }
        int end = bytes.length;
        if (end >= HEADER_SIZE) {
            end--;
            while (end > 0 && (bytes[end] & 0xC0) == 0x80) { // skip back over continuation bytes
                end--;
            }
        }
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, end));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        return data.length >= prefix.length && Arrays.equals(data, 0, prefix.length, prefix, 0, prefix.length);
    }

    /**
     * @param contentType the MIME type the file is stored and served with
     * @param extension   used for the storage key, so files keep a sensible extension on disk
     */
    public record DetectedType(String contentType, String extension) {

        public boolean isImage() {
            return contentType.startsWith("image/");
        }
    }
}
