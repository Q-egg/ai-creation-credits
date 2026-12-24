package com.aicreationcredits.service;

import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.ImageTransferMapper;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.MybatisConfig;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.mapper.ImageTaskMapper;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;

import static com.aicreationcredits.constants.ImageTaskConstants.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

class ImageTaskSettlementTest {
    private JdbcTemplate jdbc;
    private Configuration configuration;
    private final ImageFileMapper files = mock(ImageFileMapper.class);
    private final ICreditsClaimService credits = mock(ICreditsClaimService.class);
    private final ImageTask task = new ImageTask();

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE tb_project (id BIGINT, user_id BIGINT, trashed TINYINT)");
        jdbc.update("INSERT INTO tb_project VALUES (1, 7, 0)");
        jdbc.execute("CREATE TABLE tb_credit_account (user_id BIGINT PRIMARY KEY,"
                + " available_points BIGINT, frozen_points BIGINT)");
        jdbc.execute("CREATE TABLE tb_credit_ledger (user_id BIGINT, biz_id BIGINT, type INT,"
                + " available_delta BIGINT, frozen_delta BIGINT, available_after BIGINT, frozen_after BIGINT)");
        jdbc.execute("CREATE TABLE tb_image_task (id BIGINT PRIMARY KEY, user_id BIGINT, project_id BIGINT DEFAULT 1, request_id VARCHAR(64),"
                + " imported TINYINT DEFAULT 0, title VARCHAR(80), root_task_id BIGINT, retry_source_task_id BIGINT, model_code VARCHAR(64), prompt VARCHAR(500),"
                + " image_count INT DEFAULT 1, reference_points INT DEFAULT 0, cost_points INT, complexity_level INT, estimate_id VARCHAR(64), status INT, provider_model_name VARCHAR(128), provider_task_id VARCHAR(128),"
                + " result_ref VARCHAR(1024), failure_reason VARCHAR(255), deleted TINYINT NOT NULL DEFAULT 0,"
                + " submitted_at TIMESTAMP, work_version BIGINT DEFAULT 0, lease_until TIMESTAMP, recovery_until TIMESTAMP,"
                + " poll_failures INT DEFAULT 0, finish_time TIMESTAMP, create_time TIMESTAMP, next_dispatch_time TIMESTAMP)");
        jdbc.update("INSERT INTO tb_credit_account VALUES (7, 7, 3)");
        jdbc.update("INSERT INTO tb_image_task (id, user_id, cost_points, status, create_time)"
                + " VALUES (123, 7, 3, 0, CURRENT_TIMESTAMP)");

        configuration = new Configuration(new Environment("test", new JdbcTransactionFactory(), source));
        // 与生产 MyBatis-Plus 配置一致，开启下划线转驼峰。
        configuration.setMapUnderscoreToCamelCase(true);
        String mapperPath = "mapper/ImageTaskMapper.xml";
        try (InputStream input = Resources.getResourceAsStream(mapperPath)) {
            new XMLMapperBuilder(input, configuration, mapperPath, configuration.getSqlFragments()).parse();
        }
        when(files.insert(any(ImageFile.class))).thenReturn(1);
        task.setId(123L);
        task.setStatus(TASK_QUEUED);
        task.setUserId(7L);
        task.setCostPoints(3);
    }

    @Test
    void dispatchesOncePerIntervalAndSettlesACreditDeductionOnce() {
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            assertEquals(123L, mapper.findDispatchableTasks(300, null).get(0).getId());
            assertTrue(mapper.backlogFull(1));
            assertFalse(mapper.backlogFull(2));
            assertEquals(1, mapper.reserveDispatch(123, 10, 300, 0));
            assertEquals(0, mapper.reserveDispatch(123, 10, 300, 0));
            assertEquals(1, mapper.acquireWork(task, 90, 300));
            assertEquals(0, mapper.acquireWork(task, 90, 300));
            task.setWorkVersion(1);
            assertEquals(1, mapper.markSubmitting(task, 300));
            assertEquals(0, mapper.markSubmitting(task, 300));
            assertEquals(1, mapper.saveProviderTask(task, "provider-id", 10));
        }
        settle(TASK_SUCCEEDED);
        settle(TASK_SUCCEEDED);
        assertBalanceAndLedger(7, 3);
        org.mockito.Mockito.verify(credits).grantPoints(7L, 123L, 20, 9);
    }

    @Test
    void cancellingTwiceReleasesOnceAndPreventsConsumerFromStarting() {
        settle(TASK_CANCELLED);
        settle(TASK_CANCELLED);
        assertBalanceAndLedger(10, 4);
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            assertEquals(0, mapper.acquireWork(task, 90, 300));
            assertFalse(mapper.hasPendingTask(7));
            assertTrue(mapper.findDispatchableTasks(300, null).isEmpty());
        }
    }

    @Test
    void cannotCancelAfterWorkerHasTakenOwnership() {
        jdbc.update("UPDATE tb_image_task SET status = 1, provider_task_id='cloud', lease_until=TIMESTAMPADD(SECOND,90,CURRENT_TIMESTAMP)");
        settle(TASK_CANCELLED);
        assertEquals(3, jdbc.queryForObject("SELECT frozen_points FROM tb_credit_account", Integer.class));
        settle(TASK_SUCCEEDED);
        assertBalanceAndLedger(7, 3);
    }

    @Test
    void releasesFrozenPointsOnTimeoutAndIgnoresLateSuccess() {
        jdbc.update("UPDATE tb_image_task SET status = 1,"
                + " create_time = TIMESTAMPADD(SECOND, -600, CURRENT_TIMESTAMP)");
        settle(TASK_TIMED_OUT);
        settle(TASK_SUCCEEDED);
        assertBalanceAndLedger(10, 4);
        org.mockito.Mockito.verifyNoInteractions(credits);
    }

    @ParameterizedTest
    @CsvSource({"0, 0, true, false", "0, 310, true, true", "1, 290, true, false", "1, 310, true, true",
            "2, 310, false, false", "3, 0, false, false", "3, 310, false, false", "4, 310, false, false",
            "5, 0, true, false"})
    void onlyPendingTasksBlockSubmissionAndCanExpire(int status, int ageSeconds, boolean pending, boolean expired) {
        jdbc.update("UPDATE tb_image_task SET status = ?, create_time = TIMESTAMPADD(SECOND, ?, CURRENT_TIMESTAMP)",
                status, -ageSeconds);

        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            assertEquals(pending, mapper.hasPendingTask(7));
            assertFalse(mapper.hasPendingTask(8));
            assertEquals(expired ? 1 : 0, mapper.findExpiredTasks(300).size());
        }
    }

    @Test
    void claimIsExclusiveAndRejectsExpiredTasks() {
        jdbc.update("UPDATE tb_image_task SET status = 1, provider_task_id='cloud', lease_until=TIMESTAMPADD(SECOND,90,CURRENT_TIMESTAMP)");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            assertEquals(1, mapper.startTransfer(task, 300, 120));
            assertEquals(0, mapper.startTransfer(task, 300, 120));
        }
        jdbc.update("UPDATE tb_image_task SET status = 1, next_dispatch_time = NULL,"
                + " create_time = TIMESTAMPADD(SECOND, -600, CURRENT_TIMESTAMP)");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            assertEquals(0, session.getMapper(ImageTaskMapper.class).startTransfer(task, 300, 120));
        }
    }

    @Test
    void leaseTakeoverRejectsStaleReleaseAndStaleSettlement() {
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            assertEquals(1, mapper.acquireWork(task, 90, 300));
            task.setWorkVersion(1);
            task.setStatus(TASK_RUNNING);
            assertEquals(0, mapper.acquireWork(task, 90, 300));
            jdbc.update("UPDATE tb_image_task SET lease_until=TIMESTAMPADD(SECOND,-1,CURRENT_TIMESTAMP)");
            assertEquals(1, mapper.acquireWork(task, 90, 300));
            assertEquals(0, mapper.reschedule(task, 1, 0));
            assertEquals(0, mapper.markSubmitting(task, 300));
            assertEquals(0, mapper.finishTask(task, TASK_FAILED, 300, null, "stale"));
            task.setWorkVersion(2);
            assertEquals(1, mapper.markSubmitting(task, 300));
        }
    }

    @Test
    void allowsClaimedTaskToFinishAfterTimeout() {
        jdbc.update("UPDATE tb_image_task SET status = 1, provider_task_id='cloud', lease_until=TIMESTAMPADD(SECOND,90,CURRENT_TIMESTAMP)");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            assertEquals(1, session.getMapper(ImageTaskMapper.class).startTransfer(task, 300, 120));
        }
        jdbc.update("UPDATE tb_image_task SET create_time = TIMESTAMPADD(SECOND, -600, CURRENT_TIMESTAMP)");

        settle(TASK_SUCCEEDED);

        assertBalanceAndLedger(7, 3);
        assertEquals(TASK_SUCCEEDED,
                jdbc.queryForObject("SELECT status FROM tb_image_task", Integer.class));
    }

    @Test
    void recoveryDeadlineIsIndependentOfGenerationTimeout() {
        jdbc.update("UPDATE tb_image_task SET status = 1, provider_task_id='cloud', lease_until=TIMESTAMPADD(SECOND,90,CURRENT_TIMESTAMP),"
                + " create_time = TIMESTAMPADD(SECOND, -299, CURRENT_TIMESTAMP)");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            assertEquals(1, session.getMapper(ImageTaskMapper.class).startTransfer(task, 300, 120));
        }
        jdbc.update("UPDATE tb_image_task SET create_time = TIMESTAMPADD(SECOND, -600, CURRENT_TIMESTAMP)");

        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            assertTrue(session.getMapper(ImageTaskMapper.class).findExpiredTasks(300).isEmpty());
        }
        settle(TASK_TIMED_OUT);
        assertEquals(7, jdbc.queryForObject("SELECT available_points FROM tb_credit_account", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT frozen_points FROM tb_credit_account", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM tb_credit_ledger", Integer.class));

        jdbc.update("UPDATE tb_image_task SET recovery_until = TIMESTAMPADD(SECOND, -1, CURRENT_TIMESTAMP)");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            assertEquals(1, session.getMapper(ImageTaskMapper.class).findExpiredTasks(300).size());
        }
        settle(TASK_TIMED_OUT);
        assertBalanceAndLedger(10, 4);
        org.mockito.Mockito.verifyNoInteractions(credits);
    }

    @Test
    void firstPartialOutputEarnsOneRewardEvenWithRedelivery() {
        task.setCostPoints(80);
        task.setImageCount(4);
        jdbc.update("UPDATE tb_credit_account SET available_points=20, frozen_points=80");
        jdbc.update("UPDATE tb_image_task SET status=1, cost_points=80, image_count=4 WHERE id=123");
        settle(TASK_PARTIAL);
        settle(TASK_PARTIAL);
        org.mockito.Mockito.verify(credits).grantPoints(7L, 123L, 20, 9);
        assertEquals(60, jdbc.queryForObject("SELECT -frozen_delta FROM tb_credit_ledger WHERE type=3", Integer.class));
    }

    @Test
    void partialSettlementDeductsThenReleasesAndNeverReplacesTheSource() {
        insertSucceededSource();
        task.setRetrySourceTaskId(100L);
        task.setCostPoints(462);
        task.setImageCount(4);
        task.setReferencePoints(10);
        jdbc.update("UPDATE tb_credit_account SET available_points=538, frozen_points=462");
        jdbc.update("UPDATE tb_image_task SET status=1, cost_points=462, image_count=4, reference_points=10 WHERE id=123");

        settle(TASK_PARTIAL);
        settle(TASK_PARTIAL);

        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM tb_image_task WHERE id=100", Integer.class));
        org.mockito.Mockito.verifyNoInteractions(credits);
        assertEquals(349, jdbc.queryForObject("SELECT -frozen_delta FROM tb_credit_ledger WHERE type=3", Integer.class));
        assertEquals(113, jdbc.queryForObject("SELECT frozen_after FROM tb_credit_ledger WHERE type=3", Integer.class));
        assertEquals(113, jdbc.queryForObject("SELECT available_delta FROM tb_credit_ledger WHERE type=4", Integer.class));
        assertEquals(651, jdbc.queryForObject("SELECT available_after FROM tb_credit_ledger WHERE type=4", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT frozen_points FROM tb_credit_account", Integer.class));
    }

    @Test
    void historyKeepsTheMessageAndOrdersItsAttemptsEvenAfterAFailedRetry() {
        insertSucceededSource();
        jdbc.update("UPDATE tb_image_task SET status=3, root_task_id=100, finish_time=CURRENT_TIMESTAMP WHERE id=123");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            assertEquals(List.of(100L), mapper.queryMessages(new Page<>(1, 10), 7, 1L, "desc"));
            List<ImageTask> group = mapper.queryAttempts(7, null, List.of(100L));
            assertEquals(2, group.size());
            assertEquals(123L, group.get(1).getId());
            jdbc.update("UPDATE tb_image_task SET deleted=1 WHERE id=100");
            session.clearCache();
            assertEquals(List.of(100L), mapper.queryMessages(new Page<>(1, 10), 7, null, "desc"));
        }
    }

    @Test
    void historyOrdersAllMessagesBeforePagingAndBreaksTimeTiesById() {
        configuration.addInterceptor(new MybatisConfig().mybatisPlusInterceptor());
        jdbc.update("UPDATE tb_image_task SET create_time='2026-12-01 00:00:00'");
        for (int id = 1; id <= 11; id++) {
            jdbc.update("INSERT INTO tb_image_task (id, user_id, create_time) VALUES (?, 7, '2026-12-02 00:00:00')", id);
        }
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession()) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            Page<Long> first = new Page<>(1, 10);
            assertEquals(List.of(123L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L),
                    mapper.queryMessages(first, 7, 1L, "asc"));
            assertEquals(12, first.getTotal());
            assertEquals(List.of(10L, 11L), mapper.queryMessages(new Page<>(2, 10), 7, 1L, "asc"));
            assertEquals(List.of(11L, 10L), mapper.queryMessages(new Page<>(1, 2), 7, 1L, "desc"));
        }
    }

    @Test
    void countsActualOutputsIncludingRetriesAndTrashButNotPurgesOrOtherProjects() {
        jdbc.execute("CREATE TABLE tb_image_file (id BIGINT, task_id BIGINT, user_id BIGINT, trashed INT, purged INT)");
        jdbc.update("INSERT INTO tb_project VALUES (2, 7, 0), (3, 7, 1), (4, 8, 0)");
        jdbc.update("UPDATE tb_image_task SET status=6, image_count=4");
        jdbc.update("INSERT INTO tb_image_task (id, user_id, project_id, status, root_task_id) VALUES"
                + "(124, 7, 1, 2, 123), (125, 7, 2, 2, NULL), (126, 7, 3, 2, NULL), (127, 8, 4, 2, NULL)");
        jdbc.update("INSERT INTO tb_image_file VALUES (1,123,7,0,0), (2,123,7,1,0), (3,123,7,1,1),"
                + "(4,124,7,0,0), (5,125,7,0,0), (6,126,7,0,0), (7,127,8,0,0), (8,NULL,7,0,0)");
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession()) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            assertEquals(3, mapper.countHistoryImages(7, 1L));
            assertEquals(4, mapper.countHistoryImages(7, null));
            assertEquals(0, mapper.countHistoryImages(7, 3L));
            assertEquals(0, mapper.countHistoryImages(7, 4L));
        }
    }

    private void insertSucceededSource() {
        jdbc.update("INSERT INTO tb_image_task (id, user_id, cost_points, status, result_ref, create_time, finish_time)"
                + " VALUES (100, 7, 3, 2, 'image/2026-12-1/100.jpg',"
                + " TIMESTAMPADD(SECOND, -60, CURRENT_TIMESTAMP), CURRENT_TIMESTAMP)");
    }

    private void settle(int status) {
        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession()) {
            ImageTaskMapper mapper = session.getMapper(ImageTaskMapper.class);
            List<ImageFile> images = new java.util.ArrayList<>();
            if (status == TASK_SUCCEEDED || status == TASK_PARTIAL) {
                jdbc.update("UPDATE tb_image_task SET status=5,"
                        + "lease_until=TIMESTAMPADD(SECOND,90,CURRENT_TIMESTAMP), recovery_until=TIMESTAMPADD(SECOND,120,CURRENT_TIMESTAMP)"
                        + " WHERE status=1");
                int saved = status == TASK_PARTIAL ? 3 : 1;
                for (int i = 0; i < saved; i++) {
                    ImageFile file = new ImageFile();
                    file.setId(task.getId() + i);
                    file.setTaskId(task.getId());
                    file.setUserId(task.getUserId());
                    file.setObjectKey("image/2026-12-8/" + file.getId() + ".png");
                    file.setOutputNo(i + 1);
                    images.add(file);
                }
            }
            new ImageTaskSettlement(mapper, new ImageGenerationProperties(), files, credits,
                    mock(ApplicationEventPublisher.class), mock(ImageTransferMapper.class), null).finish(task, status, images, null);
            session.commit();
        }
    }

    private void assertBalanceAndLedger(int available, int type) {
        assertEquals(available, jdbc.queryForObject("SELECT available_points FROM tb_credit_account", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT frozen_points FROM tb_credit_account", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM tb_credit_ledger", Integer.class));
        assertEquals(type, jdbc.queryForObject("SELECT type FROM tb_credit_ledger", Integer.class));
    }
}
