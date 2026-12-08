package com.smartchat.smartchat.files.conversion;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Puts an image on an A4 page (landscape for wide images), centered with a small margin.
 * Photos are embedded as JPEG to keep the PDF small; anything else (screenshots, graphics,
 * transparency) is embedded losslessly so text in it stays sharp.
 */
@Component
public class ImageToPdfConverter implements Converter {

    private static final float MARGIN = 24f;
    /** Images are never enlarged beyond 96 pixels per inch, so a small icon doesn't fill the page. */
    private static final float POINTS_PER_PIXEL = 72f / 96f;

    @Override
    public boolean accepts(String contentType) {
        return ImageConverters.IMAGE_TYPES.contains(contentType);
    }

    @Override
    public ConversionFormat target() {
        return ConversionFormat.PDF;
    }

    @Override
    public String label() {
        return "PDF document";
    }

    @Override
    public boolean supportsResize() {
        return true;
    }

    @Override
    public boolean supportsQuality() {
        return true;
    }

    @Override
    public ConvertedFile convert(byte[] source, ConversionOptions options, ConversionLimits limits) throws IOException {
        BufferedImage image = ImageCodec.decode(source, limits.maxPixels(), options.maxDimension());
        boolean landscape = image.getWidth() > image.getHeight();
        PDRectangle pageSize = landscape
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                : PDRectangle.A4;

        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(pageSize);
            document.addPage(page);

            boolean photo = isJpeg(source) && !ImageCodec.hasAlpha(image);
            PDImageXObject embedded = photo
                    ? JPEGFactory.createFromImage(document, image, options.qualityOrDefault().jpegQuality())
                    : LosslessFactory.createFromImage(document, image);

            float fit = Math.min((pageSize.getWidth() - 2 * MARGIN) / image.getWidth(),
                    (pageSize.getHeight() - 2 * MARGIN) / image.getHeight());
            float scale = Math.min(fit, POINTS_PER_PIXEL);
            float width = image.getWidth() * scale;
            float height = image.getHeight() * scale;
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(embedded, (pageSize.getWidth() - width) / 2, (pageSize.getHeight() - height) / 2, width, height);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return ConvertedFile.of(out.toByteArray(), "application/pdf", "pdf");
        }
    }

    private static boolean isJpeg(byte[] bytes) {
        return bytes.length > 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8;
    }
}
