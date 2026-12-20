package com.aicreationcredits.utils;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

public final class ImageFormat {

    public static final String COVER_ERROR = "请选择不超过 5 MB 的有效 JPG、PNG 或 WebP 图片";

    // 未传图片时保留现有封面，空字节数组表示移除自定义封面。
    public static String coverFormat(byte[] bytes) {
        if (bytes.length == 0) return "";
        return bytes.length > 5 * 1024 * 1024 ? null : read(new ByteArrayInputStream(bytes));
    }

    private ImageFormat() {
    }

    public static String read(InputStream stream) {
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

                // 完整解码会占用内存，这里以 2000 万像素为上限，可按需调整
                if (width <= 0 || height <= 0 || (long) width * height > 20_000_000L) {
                    return null;
                }

                return reader.read(0) == null ? null : format;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
