package com.aicreationcredits.common;

import com.aicreationcredits.vo.ImageDownloadVO;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class ImageResponse {

    private ImageResponse() {
    }

    public static ResponseEntity<Resource> preview(ImageDownloadVO image) {
        return build(image, false);
    }

    public static ResponseEntity<Resource> download(ImageDownloadVO image) {
        return build(image, true);
    }

    private static ResponseEntity<Resource> build(ImageDownloadVO image, boolean download) {
        if (image == null) {
            return ResponseEntity.notFound().build();
        }
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(image.getContentType()))
                .contentLength(image.getContentLength());
        if (download) {
            response.header(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(image.getFileName()).build().toString());
        }
        return response.body(image.getResource());
    }
}
