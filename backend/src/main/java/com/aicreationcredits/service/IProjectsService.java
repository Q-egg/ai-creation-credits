package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ProjectSettingsDTO;
import com.aicreationcredits.entity.Project;
import com.aicreationcredits.vo.ProjectVO;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

public interface IProjectsService extends IService<Project> {
    Result<ProjectVO> addNewProject(String name);

    Result<List<ProjectVO>> listProjects();

    Result<ProjectVO> renameProject(String projectId, String name);

    Result<ProjectVO> updateSettings(String projectId, ProjectSettingsDTO settings);

    Result<Void> deleteProject(String projectId);

    Long getOrCreateDefaultProjectId(Long userId);
}
