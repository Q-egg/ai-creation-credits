package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ProjectSettingsDTO;
import com.aicreationcredits.dto.ProjectRenameDTO;
import com.aicreationcredits.service.IProjectsService;
import com.aicreationcredits.vo.ProjectVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/projects")
@RequiredArgsConstructor
public class ProjectsController {

    private final IProjectsService projectsService;

    @PostMapping("/add")
    public Result<ProjectVO> addNewProject(@RequestParam(required = false) String name) {
        return projectsService.addNewProject(name);
    }

    @GetMapping
    public Result<List<ProjectVO>> listProjects() {
        return projectsService.listProjects();
    }

    @DeleteMapping("/{projectId}")
    public Result<Void> deleteProject(@PathVariable String projectId) {
        return projectsService.deleteProject(projectId);
    }

    @PatchMapping("/{projectId}/settings")
    public Result<ProjectVO> updateSettings(@PathVariable String projectId, @RequestBody ProjectSettingsDTO settings) {
        return projectsService.updateSettings(projectId, settings);
    }

    @PatchMapping("/{projectId}")
    public Result<ProjectVO> renameProject(@PathVariable String projectId, @RequestBody ProjectRenameDTO request) {
        return projectsService.renameProject(projectId, request.getName());
    }
}
