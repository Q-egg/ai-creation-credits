package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.ImageResponse;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.AssetBatchDTO;
import com.aicreationcredits.dto.AssetQueryDTO;
import com.aicreationcredits.service.AssetService;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.vo.AssetVO;
import com.aicreationcredits.vo.ProjectCoverVO;

import lombok.RequiredArgsConstructor;

import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.List;

@RestController
@RequestMapping("/assets")
@RequiredArgsConstructor
public class AssetController {

    private final AssetService assetService;
    private final ImageFileService imageFileService;

    @GetMapping
    public Result<List<AssetVO>> getAssets(AssetQueryDTO assetQueryDTO) {
        return assetService.getAssets(assetQueryDTO);
    }

    @GetMapping("/covers")
    public Result<List<ProjectCoverVO>> projectCovers() {
        return assetService.projectCovers();
    }

    @PostMapping("/batch")
    public Result<Void> updateAssets(@RequestBody AssetBatchDTO batch) {
        return assetService.updateAssets(batch);
    }

    @PostMapping("/download")
    public ResponseEntity<StreamingResponseBody> downloadAssets(@RequestBody AssetBatchDTO batch) {
        StreamingResponseBody archive = assetService.downloadAssets(batch.getAssetIds());
        if (archive == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("application/zip"))
                .header("Content-Disposition", "attachment; filename=zaoxiang.zip").body(archive);
    }

    @GetMapping("/{assetId}/image")
    public ResponseEntity<Resource> readImage(@PathVariable long assetId,
                                              @RequestParam(defaultValue = "false") boolean thumb) {
        return ImageResponse.preview(imageFileService.loadImage(assetId,
                thumb ? ImageFileService.Scope.THUMBNAIL : ImageFileService.Scope.ASSET));
    }

    @GetMapping("/{assetId}/download")
    public ResponseEntity<Resource> downloadImage(@PathVariable long assetId) {
        return ImageResponse.download(imageFileService.loadImage(assetId, ImageFileService.Scope.ASSET));
    }
}
