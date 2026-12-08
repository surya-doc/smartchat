package com.smartchat.smartchat.files.conversion;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Decoding and encoding for the image converters, on top of ImageIO (PNG, JPEG, GIF; WebP through
 * the TwelveMonkeys plugin).
 *
 * <p>Decoding checks the size declared in the header before reading any pixels, and when the
 * result will be shrunk anyway it reads every n-th pixel only ("subsampling"), so a huge photo
 * never has to fit in memory at full size.
 */
public final class ImageCodec {

    private ImageCodec() {
    }

    /**
     * Decodes an image, turns it the right way up (phone photos store the rotation in EXIF instead
     * of rotating the pixels) and, if {@code maxDimension} is set, shrinks it to fit.
     */
    public static BufferedImage decode(byte[] bytes, long maxPixels, Integer maxDimension) throws IOException {
        BufferedImage image;
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            ImageReader reader = firstReader(stream);
            if (reader == null) {
                throw new ConversionException("This image format can't be read.");
            }
            try {
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > maxPixels) {
                    throw new ConversionException("This image is too large to convert (over "
                            + maxPixels / 1_000_000 + " megapixels).");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                if (maxDimension != null) {
                    int step = Math.max(width, height) / maxDimension;
                    if (step >= 2) {
                        param.setSourceSubsampling(step, step, 0, 0);
                    }
                }
                image = reader.read(0, param);
            } catch (IOException | RuntimeException e) {
                if (e instanceof ConversionException conversion) {
                    throw conversion;
                }
                throw new ConversionException("This image couldn't be read. It may be damaged or use an unusual color format.", e);
            } finally {
                reader.dispose();
            }
        }

        image = orient(image, ExifOrientation.read(bytes));
        return maxDimension == null ? image : scaleToFit(image, maxDimension);
    }

    /** Applies an EXIF orientation (1-8; 1 = already upright). */
    public static BufferedImage orient(BufferedImage image, int orientation) {
        if (orientation < 2 || orientation > 8) {
            return image;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        boolean swap = orientation >= 5;
        AffineTransform t = new AffineTransform();
        switch (orientation) {
            case 2 -> { t.scale(-1, 1); t.translate(-w, 0); }
            case 3 -> { t.translate(w, h); t.rotate(Math.PI); }
            case 4 -> { t.scale(1, -1); t.translate(0, -h); }
            case 5 -> { t.rotate(-Math.PI / 2); t.scale(-1, 1); }
            case 6 -> { t.translate(h, 0); t.rotate(Math.PI / 2); }
            case 7 -> { t.scale(-1, 1); t.translate(-h, 0); t.translate(0, w); t.rotate(3 * Math.PI / 2); }
            default -> { t.translate(0, w); t.rotate(3 * Math.PI / 2); } // 8
        }
        BufferedImage turned = new BufferedImage(swap ? h : w, swap ? w : h, rgbType(image));
        Graphics2D g = turned.createGraphics();
        try {
            g.drawImage(image, t, null);
        } finally {
            g.dispose();
        }
        return turned;
    }

    /**
     * Shrinks so neither side is longer than {@code maxDimension}; never enlarges. Halves the size
     * step by step first, because one big bicubic step from far away looks jagged.
     */
    public static BufferedImage scaleToFit(BufferedImage image, int maxDimension) {
        int w = image.getWidth();
        int h = image.getHeight();
        if (w <= maxDimension && h <= maxDimension) {
            return image;
        }
        double scale = (double) maxDimension / Math.max(w, h);
        int targetW = Math.max(1, (int) Math.round(w * scale));
        int targetH = Math.max(1, (int) Math.round(h * scale));

        BufferedImage current = image;
        int currentW = w;
        int currentH = h;
        do {
            currentW = Math.max(targetW, currentW / 2);
            currentH = Math.max(targetH, currentH / 2);
            current = resize(current, currentW, currentH);
        } while (currentW != targetW || currentH != targetH);
        return current;
    }

    /** Puts transparent pixels on a white background (JPEG has no transparency). */
    public static BufferedImage flatten(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_RGB) {
            return image;
        }
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    public static boolean hasAlpha(BufferedImage image) {
        return image.getColorModel().hasAlpha();
    }

    public static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(flatten(image), null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    public static byte[] encodePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) {
            throw new IOException("No PNG writer available");
        }
        return out.toByteArray();
    }

    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage resized = new BufferedImage(width, height, rgbType(source));
        Graphics2D g = resized.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return resized;
    }

    private static int rgbType(BufferedImage image) {
        return hasAlpha(image) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
    }

    private static ImageReader firstReader(ImageInputStream stream) {
        if (stream == null) {
            return null;
        }
        Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
        return readers.hasNext() ? readers.next() : null;
    }
}
