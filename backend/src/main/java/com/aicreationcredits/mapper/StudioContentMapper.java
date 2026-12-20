package com.aicreationcredits.mapper;

import com.aicreationcredits.dto.StudioContentDTO;
import com.aicreationcredits.vo.ContentReactionVO;
import lombok.Data;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface StudioContentMapper {
    List<StudioContentDTO> list(@Param("admin") boolean admin, @Param("templatesOnly") boolean templatesOnly);

    List<ContentReactionVO> reactions(@Param("userId") Long userId, @Param("contentId") Long contentId);

    int react(@Param("userId") long userId, @Param("contentId") long contentId, @Param("kind") String kind);

    int undo(@Param("userId") long userId, @Param("contentId") long contentId, @Param("kind") String kind);

    StudioContentDTO lock(long id);

    int insert(@Param("item") StudioContentDTO item, @Param("format") String format);

    int update(@Param("id") long id, @Param("item") StudioContentDTO item, @Param("format") String format);

    int delete(long id);

    @Data
    class Picture {
        private byte[] bytes;
        private String format;
    }

    Picture picture(@Param("id") long id, @Param("activity") boolean activity, @Param("admin") boolean admin);
}
