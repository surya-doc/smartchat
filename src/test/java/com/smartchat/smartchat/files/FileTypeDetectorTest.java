package com.smartchat.smartchat.files;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class FileTypeDetectorTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};
    private static final byte[] ZIP = {'P', 'K', 3, 4, 20, 0};

    @Test
    void detectsImagesFromTheirBytesWhateverTheNameSays() {
        assertThat(FileTypeDetector.detect(PNG, "holiday.jpg")).get()
                .extracting(FileTypeDetector.DetectedType::contentType).isEqualTo("image/png");
        assertThat(FileTypeDetector.detect(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, "x")).get()
                .extracting(FileTypeDetector.DetectedType::contentType).isEqualTo("image/jpeg");
        assertThat(FileTypeDetector.detect("GIF89a...".getBytes(StandardCharsets.US_ASCII), "x")).get()
                .extracting(FileTypeDetector.DetectedType::contentType).isEqualTo("image/gif");
        assertThat(FileTypeDetector.detect("RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII), "x")).get()
                .extracting(FileTypeDetector.DetectedType::contentType).isEqualTo("image/webp");
    }

    @Test
    void rejectsHtmlAndSvgEvenWhenNamedLikeImages() {
        assertThat(FileTypeDetector.detect("<html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8), "cat.png")).isEmpty();
        assertThat(FileTypeDetector.detect("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8), "logo.svg")).isEmpty();
        assertThat(FileTypeDetector.detect("MZ\u0090\0".getBytes(StandardCharsets.ISO_8859_1), "setup.exe")).isEmpty();
    }

    @Test
    void officeDocumentsAreZipFilesNamedByExtension() {
        assertThat(FileTypeDetector.detect(ZIP, "report.DOCX")).get()
                .extracting(FileTypeDetector.DetectedType::extension).isEqualTo("docx");
        assertThat(FileTypeDetector.detect(ZIP, "photos.zip")).get()
                .extracting(FileTypeDetector.DetectedType::contentType).isEqualTo("application/zip");
        assertThat(FileTypeDetector.detect("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), "cv.pdf")).get()
                .extracting(FileTypeDetector.DetectedType::contentType).isEqualTo("application/pdf");
    }

    @Test
    void textNeedsATextExtensionAndValidUtf8() {
        byte[] text = "name,score\nसूर्य,10\n".getBytes(StandardCharsets.UTF_8);
        assertThat(FileTypeDetector.detect(text, "scores.csv")).get()
                .extracting(FileTypeDetector.DetectedType::contentType).isEqualTo("text/csv");
        assertThat(FileTypeDetector.detect(text, "scores.html")).isEmpty();
        assertThat(FileTypeDetector.detect(new byte[]{'a', 0, 'b'}, "notes.txt")).isEmpty();
        assertThat(FileTypeDetector.detect(new byte[]{(byte) 0xC3, (byte) 0x28}, "notes.txt")).isEmpty(); // invalid UTF-8
    }

    @Test
    void aFullHeaderMayEndInTheMiddleOfACharacter() {
        byte[] header = new byte[FileTypeDetector.HEADER_SIZE];
        Arrays.fill(header, (byte) 'a');
        byte[] rupee = "₹".getBytes(StandardCharsets.UTF_8); // 3 bytes; keep only the first 2 at the very end
        header[header.length - 2] = rupee[0];
        header[header.length - 1] = rupee[1];

        assertThat(FileTypeDetector.isText(header)).isTrue();
    }
}
