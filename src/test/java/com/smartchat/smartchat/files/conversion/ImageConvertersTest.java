package com.smartchat.smartchat.files.conversion;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageConvertersTest {

    private final Converter toPng = new ImageConverters.ToPng();
    private final Converter toJpeg = new ImageConverters.ToJpeg();
    private final ConversionLimits limits = ConversionLimits.DEFAULT;

    @BeforeAll
    static void plugins() {
        System.setProperty("java.awt.headless", "true");
        ImageIO.scanForPlugins();
    }

    @Test
    void pngToJpegPutsTransparencyOnWhite() throws IOException {
        BufferedImage transparent = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB); // all transparent

        ConvertedFile jpeg = toJpeg.convert(png(transparent), ConversionOptions.DEFAULT, limits);

        assertThat(jpeg.contentType()).isEqualTo("image/jpeg");
        assertThat(jpeg.extension()).isEqualTo("jpg");
        BufferedImage decoded = read(jpeg.bytes());
        assertThat(new Color(decoded.getRGB(5, 5))).satisfies(c -> {
            assertThat(c.getRed()).isGreaterThan(245);
            assertThat(c.getGreen()).isGreaterThan(245);
            assertThat(c.getBlue()).isGreaterThan(245);
        });
    }

    @Test
    void lowerQualityGivesASmallerJpeg() throws IOException {
        byte[] photo = jpeg(noise(400, 300));

        ConvertedFile high = toJpeg.convert(photo, new ConversionOptions(null, ConversionOptions.Quality.HIGH), limits);
        ConvertedFile low = toJpeg.convert(photo, new ConversionOptions(null, ConversionOptions.Quality.LOW), limits);

        assertThat(low.bytes().length).isLessThan(high.bytes().length);
    }

    @Test
    void resizingShrinksTheLongSideAndKeepsTheShape() throws IOException {
        ConvertedFile result = toPng.convert(png(solid(1000, 500, Color.GREEN)), new ConversionOptions(200, null), limits);

        assertThat(result.width()).isEqualTo(200);
        assertThat(result.height()).isEqualTo(100);
        BufferedImage decoded = read(result.bytes());
        assertThat(decoded.getWidth()).isEqualTo(200);
        assertThat(decoded.getHeight()).isEqualTo(100);
    }

    @Test
    void resizingNeverEnlarges() throws IOException {
        ConvertedFile result = toPng.convert(png(solid(80, 60, Color.GREEN)), new ConversionOptions(1024, null), limits);

        assertThat(result.width()).isEqualTo(80);
        assertThat(result.height()).isEqualTo(60);
    }

    @Test
    void readsWebp() throws IOException {
        ConvertedFile result = toPng.convert(fixture("sample.webp"), ConversionOptions.DEFAULT, limits);

        BufferedImage decoded = read(result.bytes());
        assertThat(decoded.getWidth()).isEqualTo(30);
        assertThat(decoded.getHeight()).isEqualTo(20);
        assertThat(new Color(decoded.getRGB(2, 10)).getRed()).isGreaterThan(200);
        assertThat(new Color(decoded.getRGB(27, 10)).getBlue()).isGreaterThan(200);
    }

    @Test
    void turnsPhonePhotosUpright() throws IOException {
        // Stored as 40x20 (red left, blue right) with EXIF orientation 6 = "rotate 90° clockwise to view".
        ConvertedFile result = toPng.convert(fixture("rotated-exif6.jpg"), ConversionOptions.DEFAULT, limits);

        BufferedImage upright = read(result.bytes());
        assertThat(upright.getWidth()).isEqualTo(20);
        assertThat(upright.getHeight()).isEqualTo(40);
        assertThat(new Color(upright.getRGB(10, 5)).getRed()).as("red is now on top").isGreaterThan(200);
        assertThat(new Color(upright.getRGB(10, 35)).getBlue()).as("blue is now at the bottom").isGreaterThan(200);
    }

    @Test
    void refusesImagesOverThePixelLimitBeforeDecodingThem() throws IOException {
        ConversionLimits tiny = new ConversionLimits(10_000, 20, 110, 300);

        assertThatThrownBy(() -> toPng.convert(png(solid(200, 100, Color.RED)), ConversionOptions.DEFAULT, tiny))
                .isInstanceOf(ConversionException.class)
                .hasMessageContaining("too large");
    }

    @Test
    void explainsWhenTheBytesArentAnImage() {
        assertThatThrownBy(() -> toPng.convert("not an image".getBytes(), ConversionOptions.DEFAULT, limits))
                .isInstanceOf(ConversionException.class)
                .hasMessageContaining("can't be read");
    }

    @Test
    void acceptsEveryUploadableImageTypeButNothingElse() {
        assertThat(toPng.accepts("image/webp")).isTrue();
        assertThat(toJpeg.accepts("image/gif")).isTrue();
        assertThat(toJpeg.accepts("application/pdf")).isFalse();
    }

    // ---------- helpers ----------

    static BufferedImage solid(int width, int height, Color color) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, color.getRGB());
            }
        }
        return image;
    }

    private static BufferedImage noise(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        java.util.Random random = new java.util.Random(42);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, random.nextInt(0xFFFFFF));
            }
        }
        return image;
    }

    static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    static byte[] jpeg(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    static BufferedImage read(byte[] bytes) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    static byte[] fixture(String name) throws IOException {
        try (InputStream in = ImageConvertersTest.class.getResourceAsStream("/conversion/" + name)) {
            return in.readAllBytes();
        }
    }
}
