package com.fashionapp.infra;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;

/**
 * FR-44: cleaned-up clothes photos are PNGs with a transparent background. The AI classifier gets a copy whose
 * transparent parts are filled with light gray {@code #F2F2F0} (the stored photo stays transparent).
 * Pixels are composited by hand so no AWT graphics context (display) is needed.
 */
public final class TransparentImages {

    public static final int FILL_RGB = 0xF2F2F0;
    public static final String PNG = "image/png";

    private TransparentImages() {}

    /** A flattened PNG copy when {@code bytes} is a PNG with an alpha channel; empty otherwise (send as is). */
    public static Optional<byte[]> flattenIfTransparent(byte[] bytes, String contentType) {
        if (!PNG.equals(contentType) || bytes == null || bytes.length == 0) {
            return Optional.empty();
        }
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null || !source.getColorModel().hasAlpha()) {
                return Optional.empty();
            }
            return Optional.of(encodePng(flatten(source)));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    static BufferedImage flatten(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                out.setRGB(x, y, over(source.getRGB(x, y)));
            }
        }
        return out;
    }

    /** Non-premultiplied ARGB pixel drawn over the fill color. */
    static int over(int argb) {
        int alpha = (argb >>> 24) & 0xFF;
        int rgb = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int fg = (argb >>> shift) & 0xFF;
            int bg = (FILL_RGB >>> shift) & 0xFF;
            int channel = (fg * alpha + bg * (255 - alpha) + 127) / 255;
            rgb |= channel << shift;
        }
        return rgb;
    }

    private static byte[] encodePng(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) {
            throw new IOException("no PNG writer");
        }
        return out.toByteArray();
    }
}
