package com.aicreationcredits.service.impl;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.AssetBatchDTO;
import com.aicreationcredits.dto.AssetQueryDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.service.AssetService;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.AssetVO;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.aicreationcredits.vo.ProjectCoverVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import javax.annotation.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.aicreationcredits.constants.ImageTaskConstants.IMAGE_ZONE;
import static com.aicreationcredits.constants.SystemConstants.*;
import static com.aicreationcredits.utils.IdUtils.parsePositiveId;
import static com.aicreationcredits.constants.ImageTaskConstants.CATEGORIES;

@Service
public class AssetServiceImpl implements AssetService {

    @Resource
    private ImageFileMapper imageFileMapper;

    @Resource
    private ImageTaskMapper taskMapper;

    @Resource
    private ImageFileService imageFileService;

    private static final Set<String> ACTIONS = Set.of("FAVORITE", "UNFAVORITE", "TRASH", "RESTORE",
            "ADD", "REMOVE", "CATEGORY", "PURGE");

    @Override
    public Result<List<ProjectCoverVO>> projectCovers() {
        return Result.ok(imageFileMapper.projectCovers(UserHolder.getUser().getId()));
    }

    private List<Long> selection(List<String> raw) {
        if (raw == null || raw.size() > PAGE_SIZE_LIMIT) return List.of();
        List<Long> ids = new ArrayList<>();
        for (String value : raw) {
            Long id = parsePositiveId(value);
            if (id == null || ids.contains(id)) return List.of();
            ids.add(id);
        }
        return ids;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<Void> updateAssets(AssetBatchDTO batch) {
        List<Long> ids = selection(batch.getAssetIds());
        if (ids.isEmpty()) return Result.fail("请选择 1 至 50 张不同的作品");
        String action = batch.getAction();
        if (action == null || !ACTIONS.contains(action)) return Result.fail("请选择作品操作");
        if ("CATEGORY".equals(action) && (batch.getCategory() == null || !CATEGORIES.contains(batch.getCategory()))) {
            return Result.fail("作品分类无效");
        }
        long userId = UserHolder.getUser().getId();
        Long projectId = parsePositiveId(batch.getProjectId());
        if (("ADD".equals(action) || "REMOVE".equals(action))
                && (projectId == null || taskMapper.lockActiveProject(userId, projectId) == null)) {
            return Result.fail("目标项目不存在");
        }
        // 先整批锁定并核对归属，任何一张失效都不修改其他图片。
        boolean inTrash = "RESTORE".equals(action) || "PURGE".equals(action);
        if (imageFileMapper.batchOutputs(userId, ids, inTrash, true).size() != ids.size()) {
            return Result.fail("作品不存在或状态已变更，请刷新后重试");
        }
        if (("TRASH".equals(action) || "PURGE".equals(action)) && imageFileMapper.hasPublishedOutput(ids)) {
            return Result.fail("该图片已用于发布作品，请先取消所有关联发布");
        }
        if ("ADD".equals(action)) {
            imageFileMapper.addToProject(projectId, ids);
        } else if ("REMOVE".equals(action)) {
            imageFileMapper.removeFromProject(projectId, ids);
        } else {
            if ("PURGE".equals(action)) {
                if (imageFileMapper.hasProtectedOutput(ids)) {
                    return Result.fail("所选作品中有已投稿或已被任务引用的图片，不能彻底删除");
                }
                imageFileMapper.unlinkAssets(ids);
            }
            imageFileMapper.updateLibrary(userId, ids, action, batch.getCategory());
            if ("FAVORITE".equals(action) || "RESTORE".equals(action)) {
                imageFileMapper.savePublished(userId, ids, "RESTORE".equals(action));
            } else if ("UNFAVORITE".equals(action) || "TRASH".equals(action)) {
                imageFileMapper.unsavePublished(userId, ids);
            }
        }
        return Result.ok();
    }

    @Override
    public StreamingResponseBody downloadAssets(List<String> assetIds) {
        List<Long> ids = selection(assetIds);
        if (ids.isEmpty()) return null;
        List<ImageFile> files = imageFileMapper.batchOutputs(UserHolder.getUser().getId(), ids, false, false);
        if (files.size() != ids.size()) return null;
        return output -> {
            try (ZipOutputStream zip = new ZipOutputStream(output)) {
                zip.setLevel(0);
                for (ImageFile file : files) {
                    ImageDownloadVO image = imageFileService.readStoredImage(file);
                    if (image == null) throw new IOException("作品文件不可用");
                    try (InputStream input = image.getResource().getInputStream()) {
                        zip.putNextEntry(new ZipEntry(image.getFileName()));
                        if (input.transferTo(zip) != image.getContentLength()) throw new IOException("作品文件不完整");
                        zip.closeEntry();
                    }
                }
            }
        };
    }

    @Override
    public Result<List<AssetVO>> getAssets(AssetQueryDTO assetQueryDTO) {
        String projectId = assetQueryDTO.getProjectId();
        if (projectId != null && parsePositiveId(projectId) == null) {
            return Result.fail("项目 ID 无效");
        }

        if (assetQueryDTO.getCategory() != null && !CATEGORIES.contains(assetQueryDTO.getCategory())) {
            return Result.fail("作品分类无效");
        }

        Integer current = assetQueryDTO.getCurrent();
        Integer size = assetQueryDTO.getSize();
        if (current == null || current < 1
                || size == null || size < 1 || size > PAGE_SIZE_LIMIT) {
            return Result.fail(INVALID_PAGE);
        }

        LocalDate begin = assetQueryDTO.getFrom();
        LocalDate end = assetQueryDTO.getTo();
        if (begin != null && end != null && begin.isAfter(end)) {
            return Result.fail("开始日期不能晚于结束日期");
        }
        String sort = assetQueryDTO.getSort();
        if ("recommended".equals(sort)) {
            if (assetQueryDTO.isTrashed()) return Result.fail("回收站不支持推荐排序");
            LocalDate today = LocalDate.now(IMAGE_ZONE);
            LocalDate firstDay = today.minusDays(29);
            if (begin == null || begin.isBefore(firstDay)) assetQueryDTO.setFrom(firstDay);
            if (end == null || end.isAfter(today)) assetQueryDTO.setTo(today);
        } else if (!"desc".equals(sort) && !"asc".equals(sort)) {
            return Result.fail("排序方式错误");
        }

        Long userId = UserHolder.getUser().getId();
        Page<AssetVO> page = new Page<>(current, size);
        List<AssetVO> assets = imageFileMapper.queryAssets(page, userId, assetQueryDTO);
        return Result.ok(assets, page.getTotal());
    }
}
