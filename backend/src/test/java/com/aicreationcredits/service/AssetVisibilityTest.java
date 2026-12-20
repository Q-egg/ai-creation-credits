package com.aicreationcredits.service;

import com.aicreationcredits.dto.AssetQueryDTO;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.service.impl.AssetServiceImpl;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.AssetVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.ImageTaskConstants.IMAGE_ZONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

public class AssetVisibilityTest {
    private JdbcTemplate jdbc;
    private Configuration config;

    // H2 缺少 MySQL 的 DATE_FORMAT，本用例只校验作品归属。
    public static String dateFormat(String time, String pattern) {
        return time;
    }

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE DOMAIN UNSIGNED AS BIGINT");
        jdbc.execute("CREATE ALIAS DATE_FORMAT FOR 'com.aicreationcredits.service.AssetVisibilityTest.dateFormat'");
        jdbc.execute("CREATE TABLE tb_project (id BIGINT, user_id BIGINT, trashed INT, name VARCHAR)");
        jdbc.execute("CREATE TABLE tb_project_asset (project_id BIGINT, asset_id BIGINT)");
        jdbc.execute("CREATE TABLE tb_content_reaction (content_id BIGINT, user_id BIGINT, kind VARCHAR)");
        jdbc.execute("CREATE TABLE tb_image_task (id BIGINT, user_id BIGINT, project_id BIGINT, status INT,"
                + " deleted INT, title VARCHAR, prompt VARCHAR, model_code VARCHAR, quality VARCHAR, aspect_ratio VARCHAR)");
        jdbc.execute("CREATE TABLE tb_image_file (id BIGINT, user_id BIGINT, task_id BIGINT, trashed INT,"
                + " purged INT, output_no INT, content_id BIGINT, title VARCHAR, favorite INT, favorite_at TIMESTAMP, category VARCHAR, create_time TIMESTAMP)");
        jdbc.update("INSERT INTO tb_project VALUES (1,7,1,'原项目'),(2,7,0,'关联项目'),(3,8,0,'其他账号'),(4,7,0,'另一个项目')");
        jdbc.update("INSERT INTO tb_image_task (id,user_id,project_id,status,deleted) VALUES (5,7,1,2,0)");
        jdbc.update("INSERT INTO tb_image_file (id,user_id,task_id,trashed,purged) VALUES"
                + " (5,7,5,0,0),(6,7,5,0,0),(7,7,5,1,0),(8,7,5,1,1)");
        jdbc.update("INSERT INTO tb_project_asset VALUES (2,5),(4,5),(3,6),(2,7),(2,8)");

        config = new Configuration(new Environment("test", new JdbcTransactionFactory(), source));
        String path = "mapper/ImageFileMapper.xml";
        try (InputStream xml = Resources.getResourceAsStream(path)) {
            new XMLMapperBuilder(xml, config, path, config.getSqlFragments()).parse();
        }
    }

    @Test
    void publicFavoriteIsIndependentOfLikesAndOtherAccounts() {
        jdbc.update("UPDATE tb_image_file SET content_id=502, favorite=0 WHERE id=5");
        jdbc.update("INSERT INTO tb_content_reaction VALUES (502,8,'SAVE'), (502,7,'LIKE')");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession()) {
            ImageFileMapper mapper = session.getMapper(ImageFileMapper.class);
            AssetQueryDTO query = new AssetQueryDTO();
            query.setFavorite(true);
            Page<AssetVO> page = new Page<>(1, 10);
            assertTrue(mapper.queryAssets(page, 7, query).isEmpty());
            jdbc.update("INSERT INTO tb_content_reaction VALUES (502,7,'SAVE')");
            session.clearCache();
            assertTrue(mapper.queryAssets(page, 7, query).get(0).isFavorite());
        }
    }

    @Test
    void activeLinkKeepsTheWorkVisibleOnlyInOwnedActiveProjects() {
        try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession()) {
            ImageFileMapper mapper = session.getMapper(ImageFileMapper.class);
            AssetQueryDTO query = new AssetQueryDTO();
            Page<AssetVO> page = new Page<>(1, 10);
            assertEquals(1, mapper.queryAssets(page, 7, query).size());
            assertTrue(mapper.queryAssets(page, 8, query).isEmpty());
            query.setKeyword("原项目");
            assertTrue(mapper.queryAssets(page, 7, query).isEmpty());
            query.setKeyword(null);
            query.setProjectId("1");
            assertTrue(mapper.queryAssets(page, 7, query).isEmpty());
            query.setProjectId("2");
            AssetVO asset = mapper.queryAssets(page, 7, query).get(0);
            assertEquals("5", asset.getAssetId());
            assertEquals("1", asset.getProjectId());
            query.setTrashed(true);
            assertEquals("7", mapper.queryAssets(page, 7, query).get(0).getAssetId());
            List<Long> ids = List.of(5L, 6L, 7L, 8L);
            assertEquals(1, mapper.batchOutputs(7, ids, false, true).size());
            assertEquals(1, mapper.batchOutputs(7, ids, true, true).size());
            assertTrue(mapper.batchOutputs(8, ids, false, false).isEmpty());
            // H2 2.1 的多层 CTE 会丢失绑定参数，使用同一条封面 SQL 和固定的测试账号。
            String covers = config.getMappedStatement(ImageFileMapper.class.getName() + ".projectCovers")
                    .getBoundSql(null).getSql().replace("?", "7");
            List<String> results = jdbc.query(covers, (row, index) ->
                    row.getString("projectId") + "/" + row.getString("assetId") + "/" + row.getInt("count"));
            assertEquals(2, results.size());
            assertTrue(results.containsAll(List.of("2/5/1", "4/5/1")));
        }
    }

    @Test
    void recommendationsRankFavoritesFirstThenNewestTimeAndIdWithinThisAccount() {
        jdbc.update("UPDATE tb_image_file SET favorite=1, create_time='2026-12-01'");
        jdbc.update("INSERT INTO tb_image_file (id,user_id,task_id,trashed,purged,favorite,create_time) VALUES"
                + " (1,7,5,0,0,0,'2026-12-03'),(2,7,5,0,0,0,'2026-12-02'),(3,7,5,0,0,0,'2026-12-02')");
        jdbc.update("INSERT INTO tb_project_asset VALUES (2,1),(2,2),(2,3)");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession()) {
            ImageFileMapper mapper = session.getMapper(ImageFileMapper.class);
            AssetQueryDTO query = new AssetQueryDTO();
            query.setSort("recommended");
            assertEquals(List.of("5", "1", "3", "2"), mapper.queryAssets(new Page<>(1, 8), 7, query)
                    .stream().map(AssetVO::getAssetId).collect(Collectors.toList()));
            assertTrue(mapper.queryAssets(new Page<>(1, 8), 8, query).isEmpty());
        }
    }

    @Test
    void recommendationTermsMatchPromptCategoryAndActiveProjectWithoutLeakingOtherUsers() {
        jdbc.update("UPDATE tb_image_task SET prompt = '水彩山谷'");
        jdbc.update("UPDATE tb_image_file SET category = '风景自然'");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession()) {
            ImageFileMapper mapper = session.getMapper(ImageFileMapper.class);
            AssetQueryDTO query = new AssetQueryDTO();
            query.setKeyword("  水彩   风景 关联  ");
            query.setSort("recommended");
            Page<AssetVO> page = new Page<>(1, 8);
            assertEquals("5", mapper.queryAssets(page, 7, query).get(0).getAssetId());
            assertTrue(mapper.queryAssets(page, 8, query).isEmpty());
            query.setSort("desc");
            assertTrue(mapper.queryAssets(page, 7, query).isEmpty());
            query.setSort("recommended");
            query.setKeyword("水彩 原项目");
            assertTrue(mapper.queryAssets(page, 7, query).isEmpty());
        }
    }

    @Test
    void recommendationsRestrictTheRequestedWindowToThirtyBeijingDatesAndExcludeTrash() {
        AssetServiceImpl service = new AssetServiceImpl();
        ImageFileMapper mapper = mock(ImageFileMapper.class);
        ReflectionTestUtils.setField(service, "imageFileMapper", mapper);
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
        try {
            LocalDate today = LocalDate.now(IMAGE_ZONE);
            AssetQueryDTO query = new AssetQueryDTO();
            query.setSort("recommended");
            query.setFrom(today.minusDays(31));
            assertTrue(service.getAssets(query).getSuccess());
            verify(mapper).queryAssets(any(), eq(7L), eq(query));
            assertEquals(today.minusDays(29), query.getFrom());
            assertEquals(today, query.getTo());
            query.setTrashed(true);
            assertEquals("回收站不支持推荐排序", service.getAssets(query).getErrorMsg());
        } finally {
            UserHolder.removeUser();
        }
    }
}
