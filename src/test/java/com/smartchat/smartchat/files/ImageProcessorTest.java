package com.smartchat.smartchat.files;

import com.smartchat.smartchat.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageProcessorTest {

    @Test
    void photosBecomeSmallSquareJpegs() throws IOException {
        ImageProcessor.ProcessedImage avatar = ImageProcessor.toAvatar(png(1200, 800, BufferedImage.TYPE_INT_RGB));

        assertThat(avatar.contentType()).isEqualTo("image/jpeg");
        assertThat(avatar.width()).isEqualTo(ImageProcessor.AVATAR_SIZE);
        assertThat(avatar.height()).isEqualTo(ImageProcessor.AVATAR_SIZE);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(avatar.bytes()));
        assertThat(decoded.getWidth()).isEqualTo(256);
        assertThat(decoded.getHeight()).isEqualTo(256);
    }

    @Test
    void transparentImagesStayPngAndSmallOnesAreNotEnlarged() throws IOException {
        ImageProcessor.ProcessedImage avatar = ImageProcessor.toAvatar(png(100, 120, BufferedImage.TYPE_INT_ARGB));

        assertThat(avatar.contentType()).isEqualTo("image/png");
        assertThat(avatar.width()).isEqualTo(100);
    }

    @Test
    void readsDimensionsFromTheHeader() throws IOException {
        assertThat(ImageProcessor.dimensions(png(640, 480, BufferedImage.TYPE_INT_RGB)))
                .contains(new ImageProcessor.Dimensions(640, 480));
        assertThat(ImageProcessor.dimensions(new ByteArrayInputStream("not an image".getBytes()))).isEmpty();
    }

    @Test
    void somethingThatIsNotAnImageIsRejected() {
        assertThatThrownBy(() -> ImageProcessor.toAvatar(new ByteArrayInputStream("<svg/>".getBytes())))
                .isInstanceOf(BadRequestException.class);
    }

    static ByteArrayInputStream png(int width, int height, int type) throws IOException {
        BufferedImage image = new BufferedImage(width, height, type);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new ByteArrayInputStream(out.toByteArray());
    }
}
