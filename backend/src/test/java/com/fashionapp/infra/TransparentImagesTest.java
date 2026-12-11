package com.fashionapp.infra;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** FR-44: transparent parts are filled with #F2F2F0 in the copy sent to the AI. */
class TransparentImagesTest {

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("투명 PNG는 투명 부분을 #F2F2F0으로 채운 사본이 되고 불투명 픽셀은 그대로다")
    void fillsTransparentPixels() throws IOException {
        BufferedImage image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0x00000000);
        image.setRGB(1, 0, 0xFF102030);

        byte[] flat = TransparentImages.flattenIfTransparent(png(image), "image/png").orElseThrow();
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(flat));

        assertThat(decoded.getColorModel().hasAlpha()).isFalse();
        assertThat(decoded.getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xF2F2F0);
        assertThat(decoded.getRGB(1, 0) & 0xFFFFFF).isEqualTo(0x102030);
    }

    @Test
    @DisplayName("반투명 픽셀은 바탕색과 알파 비율로 섞인다")
    void blendsHalfTransparent() {
        int blended = TransparentImages.over(0x80000000);
        assertThat((blended >> 16) & 0xFF).isEqualTo((0xF2 * 127 + 127) / 255);
    }

    @Test
    @DisplayName("알파 없는 PNG·JPEG·깨진 바이트는 그대로 보낸다 (빈 결과)")
    void leavesOthersAlone() throws IOException {
        BufferedImage rgb = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        assertThat(TransparentImages.flattenIfTransparent(png(rgb), "image/png")).isEmpty();
        assertThat(TransparentImages.flattenIfTransparent(new byte[]{1, 2, 3}, "image/png")).isEmpty();
        assertThat(TransparentImages.flattenIfTransparent(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, "image/jpeg"))
                .isEmpty();
    }
}
