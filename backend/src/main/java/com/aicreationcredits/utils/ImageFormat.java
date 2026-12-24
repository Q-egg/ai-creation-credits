package com.aicreationcredits.utils;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageReadParam;
import javax.imageio.stream.ImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.concurrent.Semaphore;
import java.util.function.BiFunction;

public final class ImageFormat {

    // 限制同时展开的像素缓冲区，上传校验和列表预览共用。
    private static final Semaphore DECODERS = new Semaphore(2, true);
    public static final String COVER_ERROR = "请选择不超过 5 MB 的有效 JPG、PNG 或 WebP 图片";

    // 未传图片时保留现有封面，空字节数组表示移除自定义封面。
    public static String coverFormat(byte[] bytes) {
        if (bytes.length == 0) return "";
        return bytes.length > 5 * 1024 * 1024 ? null : read(new ByteArrayInputStream(bytes));
    }

    private ImageFormat() {
    }

    public static String read(InputStream stream) {
        return decode(stream, 0, (format, image) -> format);
    }

    public static byte[] preview(InputStream stream, int edge) {
        return decode(stream, edge, (format, image) -> resize(image, edge));
    }

    private static <T> T decode(InputStream stream, int edge, BiFunction<String, BufferedImage, T> action) {
        DECODERS.acquireUninterruptibly();
        try (InputStream raw = stream;
             ImageInputStream input = ImageIO.createImageInputStream(raw)) {
            if (input == null) {
                return null;
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                if (!"jpeg".equals(format) && !"png".equals(format) && !"webp".equals(format)) {
                    return null;
                }

                int width = reader.getWidth(0);
                int height = reader.getHeight(0);

                if (width <= 0 || height <= 0 || (long) width * height > 20_000_000L) {
                    return null;
                }

                ImageReadParam params = reader.getDefaultReadParam();
                if (edge > 0) {
                    int sample = Math.max(1, Math.max(width, height) / edge);
                    params.setSourceSubsampling(sample, sample, 0, 0);
                }
                BufferedImage image = reader.read(0, params);
                return image == null ? null : action.apply(format, image);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            DECODERS.release();
        }
    }

    private static byte[] resize(BufferedImage original, int edge) {
        double scale = Math.min(1, (double) edge / Math.max(original.getWidth(), original.getHeight()));
        int width = Math.max(1, (int) Math.round(original.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(original.getHeight() * scale));
        BufferedImage preview = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = preview.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(original, 0, 0, width, height, Color.WHITE, null);
        } finally {
            g.dispose();
        }
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            ImageIO.write(preview, "jpeg", bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }
}
