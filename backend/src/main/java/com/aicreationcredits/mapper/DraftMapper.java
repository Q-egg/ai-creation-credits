package com.aicreationcredits.mapper;

import com.aicreationcredits.vo.PostDraftVO;
import org.apache.ibatis.annotations.*;

import java.util.List;

public interface DraftMapper {
    String COLUMNS = "SELECT CAST(id AS CHAR) AS id, CAST(document AS CHAR) AS document, revision, updated_at "
            + "FROM tb_post_draft WHERE user_id = #{user} ";

    @Select(COLUMNS + "ORDER BY updated_at DESC, id DESC")
    List<PostDraftVO> list(@Param("user") long user);

    @Select(COLUMNS + "AND id = #{id} FOR UPDATE")
    PostDraftVO lock(@Param("user") long user, @Param("id") long id);

    @Select("SELECT COUNT(*) FROM tb_post_draft WHERE user_id = #{user}")
    int count(@Param("user") long user);

    @Insert("INSERT INTO tb_post_draft(user_id, document) VALUES (#{user}, #{draft.document})")
    @Options(useGeneratedKeys = true, keyProperty = "draft.id")
    void insert(@Param("user") long user, @Param("draft") PostDraftVO draft);

    @Update("UPDATE tb_post_draft SET document = #{document}, updated_at = UTC_TIMESTAMP(3), "
            + "revision = revision + 1 WHERE id = #{id} AND user_id = #{user}")
    void update(@Param("user") long user, @Param("id") long id, @Param("document") String document);

    @Delete("<script>DELETE FROM tb_post_draft WHERE user_id = #{user} AND id IN "
            + "<foreach collection='ids' item='id' open='(' close=')' separator=','>#{id}</foreach></script>")
    int delete(@Param("user") long user, @Param("ids") List<Long> ids);
}
