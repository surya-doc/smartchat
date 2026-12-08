package com.smartchat.smartchat.files.conversion;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfConvertersTest {

    private final Converter toPages = new PdfConverters.ToPngPages();
    private final Converter toText = new PdfConverters.ToText();
    private final Converter imageToPdf = new ImageToPdfConverter();

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    void aOnePagePdfBecomesOnePng() throws IOException {
        ConvertedFile result = toPages.convert(pdf("Hello"), ConversionOptions.DEFAULT, ConversionLimits.DEFAULT);

        assertThat(result.contentType()).isEqualTo("image/png");
        // A4 at 110 dpi is about 910 x 1286 pixels.
        assertThat(result.width()).isBetween(900, 920);
        assertThat(result.height()).isBetween(1280, 1295);
    }

    @Test
    void severalPagesBecomeAZipOfPngs() throws IOException {
        ConvertedFile result = toPages.convert(pdf("One", "Two", "Three"), new ConversionOptions(300, null), ConversionLimits.DEFAULT);

        assertThat(result.contentType()).isEqualTo("application/zip");
        assertThat(result.extension()).isEqualTo("zip");
        assertThat(zipEntries(result.bytes())).containsExactly("page-001.png", "page-002.png", "page-003.png");
    }

    @Test
    void onlyTheFirstPagesUpToTheLimitAreRendered() throws IOException {
        ConversionLimits twoPages = new ConversionLimits(40_000_000L, 2, 72, 300);

        ConvertedFile result = toPages.convert(pdf("1", "2", "3", "4"), ConversionOptions.DEFAULT, twoPages);

        assertThat(zipEntries(result.bytes())).hasSize(2);
    }

    @Test
    void hugePagesAreRenderedAtALowerResolution() throws IOException {
        ConversionLimits smallCanvas = new ConversionLimits(1_000_000L, 20, 300, 300);

        ConvertedFile result = toPages.convert(pdf("Big"), ConversionOptions.DEFAULT, smallCanvas);

        assertThat((long) result.width() * result.height()).isLessThanOrEqualTo(1_000_000L);
    }

    @Test
    void extractsTheText() throws IOException {
        ConvertedFile result = toText.convert(pdf("Quarterly report", "Revenue grew"), ConversionOptions.DEFAULT, ConversionLimits.DEFAULT);

        String text = new String(result.bytes());
        assertThat(result.contentType()).isEqualTo("text/plain");
        assertThat(text).contains("Quarterly report").contains("Revenue grew");
    }

    @Test
    void explainsWhenThereIsNoText() throws IOException {
        byte[] blank = pdf((String) null);

        assertThatThrownBy(() -> toText.convert(blank, ConversionOptions.DEFAULT, ConversionLimits.DEFAULT))
                .isInstanceOf(ConversionException.class)
                .hasMessageContaining("No text found");
    }

    @Test
    void explainsPasswordProtectedPdfs() throws IOException {
        byte[] locked;
        try (PDDocument document = Loader.loadPDF(pdf("Secret"))) {
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-pw", "user-pw", new AccessPermission());
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            locked = out.toByteArray();
        }

        assertThatThrownBy(() -> toText.convert(locked, ConversionOptions.DEFAULT, ConversionLimits.DEFAULT))
                .isInstanceOf(ConversionException.class)
                .hasMessageContaining("password-protected");
    }

    @Test
    void explainsDamagedFiles() {
        assertThatThrownBy(() -> toPages.convert("%PDF-1.7 garbage".getBytes(), ConversionOptions.DEFAULT, ConversionLimits.DEFAULT))
                .isInstanceOf(ConversionException.class)
                .hasMessageContaining("couldn't be read");
    }

    @Test
    void anImageBecomesAOnePagePdfInTheMatchingOrientation() throws IOException {
        byte[] wide = ImageConvertersTest.png(ImageConvertersTest.solid(800, 400, Color.ORANGE));

        ConvertedFile result = imageToPdf.convert(wide, ConversionOptions.DEFAULT, ConversionLimits.DEFAULT);

        assertThat(result.contentType()).isEqualTo("application/pdf");
        try (PDDocument document = Loader.loadPDF(result.bytes())) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            PDRectangle page = document.getPage(0).getMediaBox();
            assertThat(page.getWidth()).as("landscape").isGreaterThan(page.getHeight());
        }
    }

    @Test
    void aPhotoIsEmbeddedAsJpegToKeepThePdfSmall() throws IOException {
        byte[] photo = ImageConvertersTest.jpeg(ImageConvertersTest.solid(600, 800, Color.CYAN));

        ConvertedFile result = imageToPdf.convert(photo, ConversionOptions.DEFAULT, ConversionLimits.DEFAULT);

        assertThat(new String(result.bytes(), java.nio.charset.StandardCharsets.ISO_8859_1)).contains("/DCTDecode");
    }

    // ---------- helpers ----------

    /** A PDF with one A4 page per text (a null text gives an empty page). */
    static byte[] pdf(String... pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            for (String text : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                if (text != null) {
                    try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                        content.beginText();
                        content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                        content.newLineAtOffset(72, 700);
                        content.showText(text);
                        content.endText();
                    }
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static List<String> zipEntries(byte[] zip) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                names.add(entry.getName());
            }
        }
        return names;
    }
}
