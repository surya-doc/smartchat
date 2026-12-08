package com.smartchat.smartchat.files.conversion;

import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Set;

/** Image to image: change the format, shrink, or compress (JPEG quality). */
public final class ImageConverters {

    /** Every image type uploads accept; WebP is read through the TwelveMonkeys ImageIO plugin. */
    static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");

    private ImageConverters() {
    }

    /** Lossless; keeps transparency. Good for screenshots and graphics. */
    @Component
    public static class ToPng implements Converter {

        @Override
        public boolean accepts(String contentType) {
            return IMAGE_TYPES.contains(contentType);
        }

        @Override
        public ConversionFormat target() {
            return ConversionFormat.PNG;
        }

        @Override
        public String label() {
            return "PNG image";
        }

        @Override
        public boolean supportsResize() {
            return true;
        }

        @Override
        public ConvertedFile convert(byte[] source, ConversionOptions options, ConversionLimits limits) throws IOException {
            BufferedImage image = ImageCodec.decode(source, limits.maxPixels(), options.maxDimension());
            return new ConvertedFile(ImageCodec.encodePng(image), "image/png", "png", image.getWidth(), image.getHeight());
        }
    }

    /** Much smaller for photos; transparency becomes white. */
    @Component
    public static class ToJpeg implements Converter {

        @Override
        public boolean accepts(String contentType) {
            return IMAGE_TYPES.contains(contentType);
        }

        @Override
        public ConversionFormat target() {
            return ConversionFormat.JPG;
        }

        @Override
        public String label() {
            return "JPEG image";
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
            byte[] jpeg = ImageCodec.encodeJpeg(image, options.qualityOrDefault().jpegQuality());
            return new ConvertedFile(jpeg, "image/jpeg", "jpg", image.getWidth(), image.getHeight());
        }
    }
}
