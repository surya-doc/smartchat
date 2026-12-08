package com.smartchat.smartchat.files;

import com.smartchat.smartchat.exception.BadRequestException;
import com.smartchat.smartchat.files.conversion.ExifOrientation;
import com.smartchat.smartchat.files.conversion.ImageCodec;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Optional;

/**
 * Image helpers built on the JDK's ImageIO (PNG, JPEG, GIF, and WebP through the TwelveMonkeys plugin).
 *
 * <p>Avatars are always decoded and re-encoded rather than stored as uploaded. That shrinks them
 * to a small square, strips metadata such as the GPS location phones put in photos, and turns a
 * file that only pretends to be an image into an error instead of a stored file.
 */
public final class ImageProcessor {

    public static final int AVATAR_SIZE = 256;

    /** Refuse to decode anything bigger: a tiny file can declare a huge canvas ("decompression bomb"). */
    private static final long MAX_PIXELS = 40_000_000L;

    private ImageProcessor() {
    }

    /** Width and height from the image header, without decoding the pixels. Empty if ImageIO can't read it. */
    public static Optional<Dimensions> dimensions(InputStream input) throws IOException {
        try (ImageInputStream stream = ImageIO.createImageInputStream(input)) {
            ImageReader reader = firstReader(stream);
            if (reader == null) {
                return Optional.empty();
            }
            try {
                reader.setInput(stream, true, true);
                return Optional.of(new Dimensions(reader.getWidth(0), reader.getHeight(0)));
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * Center-crops to a square and scales down to at most {@link #AVATAR_SIZE} pixels. Phone photos
     * are turned upright first (they store the rotation in EXIF, which ImageIO ignores).
     */
    public static ProcessedImage toAvatar(InputStream input) throws IOException {
        byte[] bytes = input.readAllBytes(); // avatars are small (avatar-max-upload-size)
        BufferedImage source = ImageCodec.orient(decode(new ByteArrayInputStream(bytes)), ExifOrientation.read(bytes));
        int side = Math.min(source.getWidth(), source.getHeight());
        int x = (source.getWidth() - side) / 2;
        int y = (source.getHeight() - side) / 2;
        int size = Math.min(side, AVATAR_SIZE);

        boolean alpha = source.getColorModel().hasAlpha();
        BufferedImage avatar = new BufferedImage(size, size, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = avatar.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, size, size, x, y, x + side, y + side, null);
        } finally {
            graphics.dispose();
        }

        // PNG keeps transparency; JPEG is far smaller for photos.
        return alpha
                ? new ProcessedImage(encode(avatar, "png"), "image/png", "png", size, size)
                : new ProcessedImage(encode(avatar, "jpeg"), "image/jpeg", "jpg", size, size);
    }

    private static BufferedImage decode(InputStream input) throws IOException {
        try (ImageInputStream stream = ImageIO.createImageInputStream(input)) {
            ImageReader reader = firstReader(stream);
            if (reader == null) {
                throw new BadRequestException("Use a PNG, JPG, GIF or WebP image.");
            }
            try {
                reader.setInput(stream, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > MAX_PIXELS) {
                    throw new BadRequestException("That image is too large. Use one under 40 megapixels.");
                }
                return reader.read(0);
            } catch (IOException e) {
                throw new BadRequestException("That image couldn't be read. Try a different file.");
            } finally {
                reader.dispose();
            }
        }
    }

    private static ImageReader firstReader(ImageInputStream stream) {
        if (stream == null) {
            return null;
        }
        Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
        return readers.hasNext() ? readers.next() : null;
    }

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName(format).next();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if ("jpeg".equals(format)) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.88f);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    public record Dimensions(int width, int height) {
    }

    public record ProcessedImage(byte[] bytes, String contentType, String extension, int width, int height) {
    }
}
