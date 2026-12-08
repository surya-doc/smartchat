package com.smartchat.smartchat.files.conversion;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** PDF to page images or to plain text, with Apache PDFBox. */
public final class PdfConverters {

    static final String PDF = "application/pdf";

    private PdfConverters() {
    }

    /**
     * Opens a PDF with its working data in temporary files rather than memory, and turns the
     * "it's encrypted" error into a message the user understands.
     */
    static PDDocument open(byte[] source) throws IOException {
        try {
            return Loader.loadPDF(source, "", null, null, IOUtils.createTempFileOnlyStreamCache());
        } catch (InvalidPasswordException e) {
            throw new ConversionException("This PDF is password-protected, so it can't be converted.", e);
        } catch (IOException e) {
            throw new ConversionException("This PDF couldn't be read. It may be damaged.", e);
        }
    }

    /**
     * Each page as a PNG. One page gives a PNG; more give a ZIP of PNGs (the first
     * {@link ConversionLimits#maxPdfPages()} pages).
     */
    @Component
    public static class ToPngPages implements Converter {

        @Override
        public boolean accepts(String contentType) {
            return PDF.equals(contentType);
        }

        @Override
        public ConversionFormat target() {
            return ConversionFormat.PNG;
        }

        @Override
        public String label() {
            return "PNG images (one per page)";
        }

        @Override
        public boolean supportsResize() {
            return true;
        }

        @Override
        public ConvertedFile convert(byte[] source, ConversionOptions options, ConversionLimits limits) throws IOException {
            try (PDDocument document = open(source)) {
                int pages = Math.min(document.getNumberOfPages(), limits.maxPdfPages());
                if (pages == 0) {
                    throw new ConversionException("This PDF has no pages.");
                }
                PDFRenderer renderer = new PDFRenderer(document);
                if (pages == 1) {
                    BufferedImage image = render(document, renderer, 0, options, limits);
                    return new ConvertedFile(ImageCodec.encodePng(image), "image/png", "png", image.getWidth(), image.getHeight());
                }

                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                    for (int i = 0; i < pages; i++) {
                        zip.putNextEntry(new ZipEntry(String.format("page-%03d.png", i + 1)));
                        zip.write(ImageCodec.encodePng(render(document, renderer, i, options, limits)));
                        zip.closeEntry();
                    }
                }
                return ConvertedFile.of(bytes.toByteArray(), "application/zip", "zip");
            }
        }

        /**
         * Renders at the configured DPI, lowered for pages so big they'd exceed the pixel limit
         * (a PDF can declare a page several meters wide).
         */
        private static BufferedImage render(PDDocument document, PDFRenderer renderer, int index,
                                            ConversionOptions options, ConversionLimits limits) throws IOException {
            PDRectangle box = document.getPage(index).getCropBox();
            double squareInches = Math.max(1e-6, (box.getWidth() / 72.0) * (box.getHeight() / 72.0));
            float dpi = (float) Math.min(limits.pdfDpi(), Math.sqrt(limits.maxPixels() / squareInches));
            BufferedImage image = renderer.renderImageWithDPI(index, Math.max(dpi, 1f), ImageType.RGB);
            return options.maxDimension() == null ? image : ImageCodec.scaleToFit(image, options.maxDimension());
        }
    }

    /** The text of the PDF. Scanned PDFs are only pictures of text, so they give nothing. */
    @Component
    public static class ToText implements Converter {

        @Override
        public boolean accepts(String contentType) {
            return PDF.equals(contentType);
        }

        @Override
        public ConversionFormat target() {
            return ConversionFormat.TXT;
        }

        @Override
        public String label() {
            return "Text (extract the words)";
        }

        @Override
        public ConvertedFile convert(byte[] source, ConversionOptions options, ConversionLimits limits) throws IOException {
            String text = extractText(source, limits.maxTextPages());
            if (text.isBlank()) {
                throw new ConversionException("No text found in this PDF. It may be a scan (pictures of pages).");
            }
            return ConvertedFile.of(text.getBytes(StandardCharsets.UTF_8), "text/plain", "txt");
        }
    }

    /** The text of the first {@code maxPages} pages, without NUL characters (which aren't valid in a text file). */
    public static String extractText(byte[] pdf, int maxPages) throws IOException {
        try (PDDocument document = open(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setEndPage(Math.min(document.getNumberOfPages(), maxPages));
            stripper.setLineSeparator("\n");
            return stripper.getText(document).replace("\u0000", "").strip();
        }
    }
}
