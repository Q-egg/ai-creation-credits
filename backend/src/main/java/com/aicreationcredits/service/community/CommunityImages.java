package com.aicreationcredits.service.community;

import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.exception.CommunityException;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.PostMapper;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.service.ImagePreviews;
import com.aicreationcredits.utils.ImageFormat;
import com.aicreationcredits.vo.ImageDownloadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class CommunityImages {
    private final PostMapper posts;
    private final ImageFileMapper files;
    private final ImageFileService storage;
    private final ImagePreviews previews;

    public ImageDownloadVO image(long image, boolean original, boolean thumbnail) {
        // 每次先按本次查看者鉴权，缓存只保存缩略图字节，绝不缓存原图地址或权限。
        ImageFile file = posts.file(viewerId(), image, original);
        if (file == null) return null;
        if (original) return storage.readStoredImage(file);
        return previews.preview(file, thumbnail);
    }

    public byte[] ownAsset(long id) {
        List<ImageFile> owned = files.batchOutputs(viewerId(), List.of(id), false, false);
        require(!owned.isEmpty(), "只能发送本人的有效资产");
        byte[] image = previews.detail(owned.get(0));
        require(image != null, "图片暂不可用");
        return image;
    }

    public byte[] photo(MultipartFile upload) {
        require(!upload.isEmpty() && upload.getSize() <= 10 * 1024 * 1024, "请选择 10 MB 以内的图片");
        try {
            byte[] data = ImageFormat.preview(upload.getInputStream(), 1440);
            require(data != null, "请选择 JPG、PNG 或 WebP 图片");
            return data;
        } catch (IOException e) {
            throw new CommunityException("无法读取图片");
        }
    }
}
