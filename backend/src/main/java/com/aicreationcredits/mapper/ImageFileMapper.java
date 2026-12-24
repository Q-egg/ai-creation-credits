package com.aicreationcredits.mapper;

import com.aicreationcredits.dto.AssetQueryDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.vo.AssetVO;
import com.aicreationcredits.vo.ProjectCoverVO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

public interface ImageFileMapper extends BaseMapper<ImageFile> {

    List<AssetVO> queryAssets(Page<AssetVO> page, @Param("userId") long userId, @Param("query") AssetQueryDTO query);

    List<ProjectCoverVO> projectCovers(@Param("userId") long userId);

    List<ImageFile> batchOutputs(@Param("userId") long userId, @Param("ids") List<Long> ids,
                                 @Param("trashed") boolean trashed, @Param("lock") boolean lock);

    int savePublished(@Param("userId") long userId, @Param("ids") List<Long> ids,
                      @Param("restore") boolean restore);

    int unsavePublished(@Param("userId") long userId, @Param("ids") List<Long> ids);

    int updateLibrary(@Param("userId") long userId, @Param("ids") List<Long> ids,
                      @Param("action") String action, @Param("category") String category);

    int addToProject(@Param("projectId") long projectId, @Param("ids") List<Long> ids);

    int removeFromProject(@Param("projectId") long projectId, @Param("ids") List<Long> ids);

    List<ImageFile> findAvailable(@Param("userId") long userId, @Param("ids") List<Long> ids,
                                  @Param("lock") boolean lock);

    List<ImageFile> findOutputs(@Param("userId") long userId, @Param("taskIds") List<Long> taskIds);

    List<ImageFile> findReferences(@Param("userId") long userId, @Param("taskId") long taskId);

    int insertReferences(@Param("taskId") long taskId, @Param("ids") List<Long> ids);

    int retainUploads(@Param("userId") long userId, @Param("ids") List<Long> ids);

    boolean hasPublishedOutput(@Param("ids") List<Long> ids);

    boolean hasProtectedOutput(@Param("ids") List<Long> ids);

    int unlinkAssets(@Param("ids") List<Long> ids);

    Optional<byte[]> thumbnail(@Param("key") String key);

    List<ImageFile> missingThumbnails();

    int claimThumbnail(@Param("key") String key);

    int saveThumbnail(@Param("key") String key, @Param("data") byte[] data);

    int pruneThumbnails();

    List<ImageFile> findPurges();

    int finishPurge(@Param("id") long id);

    List<Long> findExpired();

    ImageFile lockExpired(@Param("id") long id);
}
