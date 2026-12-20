package com.aicreationcredits.mapper;

import com.aicreationcredits.dto.PostDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.vo.PostVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface PostMapper {
    Long author(@Param("id") long id);
    Long lockOwn(@Param("viewer") long viewer, @Param("id") long id);
    PostVO detail(@Param("viewer") long viewer, @Param("id") long id);
    List<PostVO.Picture> pictures(@Param("viewer") long viewer, @Param("id") long id);
    ImageFile file(@Param("viewer") long viewer, @Param("image") long image, @Param("original") boolean original);
    List<Long> excluded(@Param("id") long id);
    int insert(@Param("post") PostVO post, @Param("author") long author, @Param("form") PostDTO form);
    void update(@Param("id") long id, @Param("form") PostDTO form);
    void picturesUpsert(@Param("id") long id, @Param("images") List<PostDTO.Picture> images);
    void clearExcluded(@Param("id") long id);
    void exclude(@Param("id") long id, @Param("ids") List<Long> ids);
    void delete(@Param("id") long id);
    void react(@Param("viewer") long viewer, @Param("id") long id, @Param("kind") String kind);
    void undo(@Param("viewer") long viewer, @Param("id") long id, @Param("kind") String kind);

    List<Long> pins(@Param("author") long author);
    int clearPins(@Param("author") long author);
    int setPins(@Param("author") long author, @Param("ids") List<Long> ids);
    List<PostVO> links(@Param("author") long author, @Param("asset") long asset);
    void view(@Param("id") long id, @Param("visitor") String visitor);
    PostVO.Stats stats(@Param("id") long id, @Param("author") long author);

    Long remixAuthor(@Param("viewer") long viewer, @Param("image") long image);
    void startRemix(@Param("task") long task, @Param("image") long image, @Param("viewer") long viewer);
    Long remixImage(@Param("task") long task);
    void completeRemix(@Param("task") long task);
}
