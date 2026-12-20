package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.ImageResponse;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.vo.ImageUploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/image-files")
@RequiredArgsConstructor
public class ImageFileController {

    private final ImageFileService files;

    @PostMapping
    public Result<ImageUploadVO> upload(@RequestParam(required = false) MultipartFile file) {
        return files.upload(file);
    }

    @GetMapping("/{fileId}/image")
    public ResponseEntity<Resource> preview(@PathVariable long fileId) {
        return ImageResponse.preview(files.loadImage(fileId, ImageFileService.Scope.REFERENCE));
    }
}
