package com.fashionapp.domain.clothes;

import com.fashionapp.infra.AiServerClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** FR-44: the AI gets a copy of a transparent PNG with its transparent parts filled #F2F2F0. */
class ClothesClassifierTransparencyTest {

    private static byte[] transparentPng() throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(1, 1, 0xFF000000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("투명 PNG 업로드는 채운 사본을 같은 파일 이름으로 분류에 보낸다")
    void sendsFlattenedCopyOfUpload() throws IOException {
        AiServerClient client = mock(AiServerClient.class);
        new ClothesClassifier(client).classify(
                new MockMultipartFile("image", "top_white_shirt.png", "image/png", transparentPng()));

        ArgumentCaptor<byte[]> sent = ArgumentCaptor.forClass(byte[].class);
        verify(client).classifyClothes(sent.capture(), eq("top_white_shirt.png"), eq("image/png"));
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(sent.getValue()));
        assertThat(decoded.getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xF2F2F0);
        assertThat(decoded.getRGB(1, 1) & 0xFFFFFF).isEqualTo(0x000000);
    }

    @Test
    @DisplayName("JPEG 업로드는 그대로 보낸다")
    void sendsJpegAsIs() {
        AiServerClient client = mock(AiServerClient.class);
        MockMultipartFile jpeg = new MockMultipartFile("image", "a.jpg", "image/jpeg", new byte[]{1, 2, 3});
        new ClothesClassifier(client).classify(jpeg);
        verify(client).classifyClothes(jpeg);
    }

    @Test
    @DisplayName("저장된 투명 PNG를 다시 분류할 때도 채운 사본을 보낸다")
    void reclassifyFlattensStoredPng() throws IOException {
        AiServerClient client = mock(AiServerClient.class);
        byte[] original = transparentPng();
        new ClothesClassifier(client).classify(original, "x.png", "image/png");

        ArgumentCaptor<byte[]> sent = ArgumentCaptor.forClass(byte[].class);
        verify(client).classifyClothes(sent.capture(), eq("x.png"), eq("image/png"));
        assertThat(sent.getValue()).isNotEqualTo(original);
        assertThat(ImageIO.read(new ByteArrayInputStream(sent.getValue())).getColorModel().hasAlpha()).isFalse();
    }
}
