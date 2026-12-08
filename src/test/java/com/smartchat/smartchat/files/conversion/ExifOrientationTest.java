package com.smartchat.smartchat.files.conversion;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class ExifOrientationTest {

    /** 2x1: red on the left, blue on the right. */
    private static BufferedImage redBlue() {
        BufferedImage image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, Color.RED.getRGB());
        image.setRGB(1, 0, Color.BLUE.getRGB());
        return image;
    }

    @Test
    void orientation6RotatesClockwise() {
        BufferedImage turned = ImageCodec.orient(redBlue(), 6);

        assertThat(turned.getWidth()).isEqualTo(1);
        assertThat(turned.getHeight()).isEqualTo(2);
        assertThat(turned.getRGB(0, 0)).isEqualTo(Color.RED.getRGB());
        assertThat(turned.getRGB(0, 1)).isEqualTo(Color.BLUE.getRGB());
    }

    @Test
    void orientation8RotatesCounterClockwise() {
        BufferedImage turned = ImageCodec.orient(redBlue(), 8);

        assertThat(turned.getWidth()).isEqualTo(1);
        assertThat(turned.getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
        assertThat(turned.getRGB(0, 1)).isEqualTo(Color.RED.getRGB());
    }

    @Test
    void orientation3TurnsUpsideDown() {
        BufferedImage turned = ImageCodec.orient(redBlue(), 3);

        assertThat(turned.getRGB(0, 0)).isEqualTo(Color.BLUE.getRGB());
        assertThat(turned.getRGB(1, 0)).isEqualTo(Color.RED.getRGB());
    }

    @Test
    void orientation1AndUnknownValuesLeaveTheImageAlone() {
        BufferedImage image = redBlue();
        assertThat(ImageCodec.orient(image, 1)).isSameAs(image);
        assertThat(ImageCodec.orient(image, 0)).isSameAs(image);
        assertThat(ImageCodec.orient(image, 9)).isSameAs(image);
    }

    @Test
    void readsABigEndianExifSegment() {
        assertThat(ExifOrientation.read(jpegWithOrientation(8))).isEqualTo(8);
    }

    @Test
    void treatsAnythingElseAsUpright() {
        assertThat(ExifOrientation.read(new byte[0])).isEqualTo(1);
        assertThat(ExifOrientation.read("%PDF-1.7".getBytes())).isEqualTo(1);
        // A JPEG start followed by garbage segment lengths.
        assertThat(ExifOrientation.read(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0x7F, 0x7F})).isEqualTo(1);
    }

    /** SOI, then an APP1 "Exif" segment holding a big-endian TIFF header with one IFD entry. */
    private static byte[] jpegWithOrientation(int orientation) {
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        tiff.writeBytes(new byte[]{'M', 'M', 0, 42, 0, 0, 0, 8}); // header, IFD at offset 8
        tiff.writeBytes(new byte[]{0, 1});                       // one entry
        tiff.writeBytes(new byte[]{0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0});
        tiff.writeBytes(new byte[]{0, 0, 0, 0});                 // no next IFD
        byte[] body = tiff.toByteArray();

        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        jpeg.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1});
        int length = 2 + 6 + body.length;
        jpeg.write(length >> 8);
        jpeg.write(length & 0xFF);
        jpeg.writeBytes(new byte[]{'E', 'x', 'i', 'f', 0, 0});
        jpeg.writeBytes(body);
        jpeg.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD9});
        return jpeg.toByteArray();
    }
}
