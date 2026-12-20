package com.aicreationcredits.service.community;

import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.exception.CommunityException;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.PostMapper;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.utils.ImageFormat;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class CommunityImages {
    private final PostMapper posts;
    private final ImageFileMapper files;
    private final ImageFileService storage;
    private final Cache<String, byte[]> previews = Caffeine.newBuilder()
            .maximumWeight(64 * 1024 * 1024)
            .weigher((String key, byte[] bytes) -> bytes.length).build();

    public ImageDownloadVO image(long image, boolean original, boolean thumbnail) {
        // 每次先按本次查看者鉴权，缓存只保存缩略图字节，绝不缓存原图地址或权限。
        ImageFile file = posts.file(viewerId(), image, original);
        if (file == null) return null;
        if (original) return storage.readStoredImage(file);
        return jpeg(render(file, thumbnail ? 560 : 1440));
    }

    public byte[] ownAsset(long id) {
        List<ImageFile> owned = files.batchOutputs(viewerId(), List.of(id), false, false);
        require(!owned.isEmpty(), "只能发送本人的有效资产");
        return render(owned.get(0), 1440);
    }

    public byte[] photo(MultipartFile upload) {
        require(!upload.isEmpty() && upload.getSize() <= 10 * 1024 * 1024, "请选择 10 MB 以内的图片");
        try {
            byte[] bytes = upload.getBytes();
            require(ImageFormat.read(new ByteArrayInputStream(bytes)) != null, "请选择 JPG、PNG 或 WebP 图片");
            return resize(new ByteArrayInputStream(bytes), 1440);
        } catch (IOException e) {
            throw new CommunityException("无法读取图片");
        }
    }

    public ImageDownloadVO jpeg(byte[] data) {
        return data == null ? null : new ImageDownloadVO(new ByteArrayResource(data), data.length, "image/jpeg", "preview.jpg");
    }

    private byte[] render(ImageFile file, int edge) {
        return previews.get(file.getObjectKey() + "/" + edge, key -> {
            ImageDownloadVO source = storage.readStoredImage(file);
            require(source != null, "图片暂不可用");
            try (InputStream input = source.getResource().getInputStream()) {
                return resize(input, edge);
            } catch (IOException e) {
                throw new CommunityException("图片预览失败");
            }
        });
    }

    private byte[] resize(InputStream input, int edge) throws IOException {
        BufferedImage original = ImageIO.read(input);
        require(original != null, "无法识别图片格式");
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
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(preview, "jpeg", bytes);
        return bytes.toByteArray();
    }
}
