package com.aicreationcredits.service;

import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.dto.ProjectSettingsDTO;
import com.aicreationcredits.mapper.ProjectMapper;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.service.impl.ProjectsServiceImpl;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ProjectVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProjectsServiceTest {

    private final ProjectsServiceImpl service = new ProjectsServiceImpl();
    private SqlSession session;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE tb_user (id BIGINT PRIMARY KEY)");
        jdbc.execute("INSERT INTO tb_user VALUES (7), (8)");
        jdbc.execute("CREATE TABLE tb_project (id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT,"
                + " name VARCHAR(60), is_default BOOLEAN, starred BOOLEAN, group_name VARCHAR(15),"
                + " opened_at DATETIME(3), trashed BOOLEAN, create_time DATETIME(3), update_time DATETIME(3))");
        MybatisConfiguration config = new MybatisConfiguration(new Environment("test", new JdbcTransactionFactory(), source));
        config.addMapper(ProjectMapper.class);
        config.addMapper(UserMapper.class);
        session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(true);
        ReflectionTestUtils.setField(service, "baseMapper", session.getMapper(ProjectMapper.class));
        ReflectionTestUtils.setField(service, "userMapper", session.getMapper(UserMapper.class));
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
        session.close();
    }

    @Test
    void listCreatesOneDefaultAndExcludesOtherUsers() {
        Long other = service.getOrCreateDefaultProjectId(8L);
        ProjectVO created = service.addNewProject(null).getData();
        List<ProjectVO> projects = service.listProjects().getData();
        assertEquals(2, projects.size());
        assertTrue(projects.get(0).getIsDefault());
        assertEquals(created, projects.get(1));
        assertEquals(projects, service.listProjects().getData());
        assertEquals(projects.get(0).getProjectId(), service.getOrCreateDefaultProjectId(7L).toString());
        assertFalse(service.renameProject(other.toString(), "越权").getSuccess());
    }

    @Test
    void settingsArePrivateAndDefaultProjectCannotBeTrashed() {
        ProjectSettingsDTO settings = new ProjectSettingsDTO();
        settings.setStarred(true);
        settings.setOpened(true);
        settings.setGroupName("  山水  ");
        String id = service.addNewProject("春").getData().getProjectId();
        String defaultId = service.listProjects().getData().get(0).getProjectId();
        assertFalse(service.updateSettings(service.getOrCreateDefaultProjectId(8L).toString(), settings).getSuccess());
        ProjectVO saved = service.updateSettings(id, settings).getData();
        assertEquals("山水", saved.getGroupName());
        assertNotNull(saved.getOpenedAt());
        assertTrue(saved.isStarred());
        settings.setTrashed(true);
        assertFalse(service.updateSettings(defaultId, settings).getSuccess());
        assertTrue(service.updateSettings(id, settings).getData().isTrashed());
        settings.setTrashed(false);
        settings.setGroupName("");
        service.updateSettings(id, settings);
        ProjectVO restored = service.listProjects().getData().get(1);
        assertFalse(restored.isTrashed());
        assertEquals("", restored.getGroupName());
        assertTrue(restored.isStarred());
    }

    @Test
    void onlyRecycledProjectsMoveTheirHistoryToDefault() {
        jdbc.execute("CREATE TABLE tb_image_task (user_id BIGINT, project_id BIGINT, request_project_id BIGINT)");
        jdbc.execute("CREATE TABLE tb_project_asset (project_id BIGINT, asset_id BIGINT)");
        String id = service.addNewProject("草稿").getData().getProjectId();
        String target = service.listProjects().getData().get(0).getProjectId();
        jdbc.update("INSERT INTO tb_image_task VALUES (7, ?, NULL)", id);
        jdbc.update("INSERT INTO tb_project_asset VALUES (?, 33), (?, 33)", id, target);
        assertFalse(service.deleteProject(target).getSuccess());
        assertFalse(service.deleteProject(id).getSuccess());
        ProjectSettingsDTO settings = new ProjectSettingsDTO();
        settings.setTrashed(true);
        assertTrue(service.updateSettings(id, settings).getSuccess());
        assertTrue(service.deleteProject(id).getSuccess());
        assertEquals(target, jdbc.queryForObject("SELECT project_id FROM tb_image_task", String.class));
        assertEquals(id, jdbc.queryForObject("SELECT request_project_id FROM tb_image_task", String.class));
        assertEquals(target, jdbc.queryForObject("SELECT project_id FROM tb_project_asset", String.class));
        assertEquals(1, service.listProjects().getData().size());
    }

    @Test
    void renameCountsCodePointsAndKeepsTheDefaultProject() {
        String id = service.listProjects().getData().get(0).getProjectId();
        String name = "纸".repeat(14) + "🌸";
        assertTrue(service.renameProject(id, " " + name + " ").getSuccess());
        assertFalse(service.renameProject(id, name + "花").getSuccess());
        assertFalse(service.renameProject(id, "  ").getSuccess());
        ProjectVO project = service.listProjects().getData().get(0);
        assertEquals(name, project.getName());
        assertTrue(project.getIsDefault());
    }
}
