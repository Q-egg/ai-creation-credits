package com.aicreationcredits.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ProjectSettingsDTO;
import com.aicreationcredits.entity.Project;
import com.aicreationcredits.mapper.ProjectMapper;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.service.IProjectsService;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ProjectVO;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.ProjectConstants.*;
import static com.aicreationcredits.utils.IdUtils.parsePositiveId;

@Service
public class ProjectsServiceImpl extends ServiceImpl<ProjectMapper, Project> implements IProjectsService {

    @Resource
    private UserMapper userMapper;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<ProjectVO> addNewProject(String name) {

        Long userId = UserHolder.getUser().getId();
        String projectName = StrUtil.trim(name);

        if (StrUtil.isEmpty(projectName)) {
            if (userMapper.lockById(userId) == null) {
                return Result.fail("用户不存在");
            }
            projectName = generateProjectName(userId);
        }

        if (projectName.codePointCount(0, projectName.length()) > NAME_MAX_LENGTH) {
            return Result.fail("项目名称不能超过" + NAME_MAX_LENGTH + "字");
        }

        return Result.ok(toProjectVO(createProject(userId, projectName, false)));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<List<ProjectVO>> listProjects() {
        Long userId = UserHolder.getUser().getId();
        userMapper.lockById(userId);
        List<Project> projects = query().eq("user_id", userId)
                .orderByDesc("is_default")
                .orderByAsc("id").list();
        if (projects.isEmpty() || !projects.get(0).getIsDefault()) {
            projects.add(0, createProject(userId, DEFAULT_PROJECT_NAME, true));
        }
        return Result.ok(projects.stream().map(this::toProjectVO).collect(Collectors.toList()));
    }

    @Override
    @Transactional
    public Result<ProjectVO> updateSettings(String projectId, ProjectSettingsDTO settings) {
        Long id = parsePositiveId(projectId);
        Project project = id == null ? null : query().eq("id", id)
                .eq("user_id", UserHolder.getUser().getId()).last("FOR UPDATE").one();
        if (project == null) {
            return Result.fail("项目不存在");
        }
        if (Boolean.TRUE.equals(settings.getTrashed()) && project.getIsDefault()) {
            return Result.fail("默认项目不能移入回收站");
        }
        if (project.isTrashed() && !Boolean.FALSE.equals(settings.getTrashed())) {
            return Result.fail("请先恢复项目");
        }
        if (settings.getGroupName() != null) {
            String group = StrUtil.trim(settings.getGroupName());
            if (group.codePointCount(0, group.length()) > NAME_MAX_LENGTH) {
                return Result.fail("分组名称不能超过" + NAME_MAX_LENGTH + "字");
            }
            project.setGroupName(group);
        }
        if (settings.getStarred() != null) project.setStarred(settings.getStarred());
        if (settings.getTrashed() != null) project.setTrashed(settings.getTrashed());
        if (Boolean.TRUE.equals(settings.getOpened())) {
            project.setOpenedAt(LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS));
        }
        project.setUpdateTime(LocalDateTime.now(ZoneOffset.UTC));
        if (!updateById(project)) {
            throw new IllegalStateException("项目设置保存失败");
        }
        return Result.ok(toProjectVO(project));
    }

    @Override
    public Result<ProjectVO> renameProject(String projectId, String name) {
        String projectName = StrUtil.trim(name);
        if (StrUtil.isEmpty(projectName) || projectName.codePointCount(0, projectName.length()) > NAME_MAX_LENGTH) {
            return Result.fail("项目名称须为 1–" + NAME_MAX_LENGTH + " 字");
        }
        Long id = parsePositiveId(projectId);
        Project project = id == null ? null : query().eq("id", id)
                .eq("user_id", UserHolder.getUser().getId()).one();
        if (project == null || project.isTrashed()) {
            return Result.fail("项目不存在");
        }
        if (!update().eq("trashed", false).eq("id", id).eq("user_id", project.getUserId()).set("name", projectName).update()) {
            return Result.fail("项目重命名失败");
        }
        project.setName(projectName);
        return Result.ok(toProjectVO(project));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<Void> deleteProject(String projectId) {
        Long id = parsePositiveId(projectId);
        long userId = UserHolder.getUser().getId();
        if (id == null) return Result.fail("项目 ID 无效");
        Project project = query().eq("id", id).eq("user_id", userId).last("FOR UPDATE").one();
        if (project == null || project.getIsDefault() || !project.isTrashed()) {
            return Result.fail("只能彻底删除回收站中的非默认项目");
        }
        long target = getOrCreateDefaultProjectId(userId);
        getBaseMapper().moveHistory(userId, id, target);
        getBaseMapper().clearLinks(id);
        if (!removeById(id)) throw new IllegalStateException("删除项目失败");
        return Result.ok();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long getOrCreateDefaultProjectId(Long userId) {
        userMapper.lockById(userId);
        Project project = query().select("id")
                .eq("user_id", userId).eq("is_default", true).one();
        return project == null ? createProject(userId, DEFAULT_PROJECT_NAME, true).getId() : project.getId();
    }

    private Project createProject(Long userId, String name, boolean isDefault) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        Project project = new Project();
        project.setUserId(userId);
        project.setName(name);
        project.setIsDefault(isDefault);
        project.setCreateTime(now);
        project.setUpdateTime(now);
        if (!save(project)) {
            throw new IllegalStateException("新建项目失败");
        }
        return project;
    }

    private ProjectVO toProjectVO(Project project) {
        return new ProjectVO(project.getId().toString(), project.getName(), project.getIsDefault(),
                project.getCreateTime().toInstant(ZoneOffset.UTC).toString(), project.isStarred(), project.getGroupName(),
                project.getOpenedAt() == null ? null : project.getOpenedAt().toInstant(ZoneOffset.UTC).toString(),
                project.isTrashed());
    }

    private String generateProjectName(Long userId) {
        List<Project> projects = query()
                .select("name")
                .eq("user_id", userId)
                .likeRight("name", NO_NAME_PROJECT_NAME)
                .list();

        BigInteger maxNumber = BigInteger.ZERO;

        for (Project project : projects) {
            Matcher matcher = AUTO_NAME_PATTERN.matcher(project.getName());
            if (matcher.matches()) {
                maxNumber = maxNumber.max(new BigInteger(matcher.group(1)));
            }
        }

        return String.format(Locale.ROOT, NO_NAME_PROJECT_NAME + "%02d", maxNumber.add(BigInteger.ONE));
    }
}
