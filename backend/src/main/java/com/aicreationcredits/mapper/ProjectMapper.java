package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.Project;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Delete;

public interface ProjectMapper extends BaseMapper<Project> {

    @Update("UPDATE tb_image_task SET request_project_id = project_id, project_id = #{target} "
            + "WHERE user_id = #{userId} AND project_id = #{source}")
    int moveHistory(@Param("userId") long userId, @Param("source") long source, @Param("target") long target);

    @Delete("DELETE FROM tb_project_asset WHERE project_id = #{projectId}")
    int clearLinks(@Param("projectId") long projectId);
}
