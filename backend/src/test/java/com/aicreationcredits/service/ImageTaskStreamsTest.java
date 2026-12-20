package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.controller.user.ImageTaskController;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import com.aicreationcredits.vo.ImageTaskVO;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.event.TransactionalEventListenerFactory;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class ImageTaskStreamsTest {
    @Test
    void onlyCommittedImagesReachTheOwningUser() throws Exception {
        ImageTask task = new ImageTask();
        task.setId(123L);
        task.setStatus(TASK_RUNNING);
        task.setCreateTime(LocalDateTime.now());
        ImageFile file = new ImageFile();
        file.setId(456L);
        file.setTaskId(task.getId());
        var tasks = mock(IImageTaskService.class);
        when(tasks.queryImageTask("123")).thenReturn(Result.ok(new ImageTaskVO.Detail(task, List.of())));
        var user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);

        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(IImageTaskService.class, () -> tasks);
            context.register(TransactionalEventListenerFactory.class, ImageTaskStreams.class);
            context.refresh();
            var streams = context.getBean(ImageTaskStreams.class);
            var mvc = MockMvcBuilders.standaloneSetup(
                    new ImageTaskController(tasks, mock(ImageFileService.class), streams)).build();
            var result = mvc.perform(get("/image-tasks/123/events")).andReturn();
            var response = result.getResponse();
            assertTrue(response.getContentAsString().contains("generating"));
            assertEquals("no", response.getHeader("X-Accel-Buffering"));

            var source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:progress");
            var transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
            var images = List.of(new ImageTaskVO.Image(file));
            var done = new ImageTaskProgressVO(7L, "123", TASK_SUCCEEDED, "settled", 1, 1, images);
            context.publishEvent(new ImageTaskProgressVO(8L, "123", TASK_SUCCEEDED, "settled", 1, 1, images));
            transaction.executeWithoutResult(status -> {
                context.publishEvent(done);
                status.setRollbackOnly();
            });
            assertFalse(response.getContentAsString().contains("assetId"));
            int initialSize = response.getContentAsByteArray().length;
            transaction.executeWithoutResult(status -> {
                context.publishEvent(done);
                assertEquals(initialSize, response.getContentAsByteArray().length);
            });
            String body = response.getContentAsString();
            assertTrue(body.contains("/api/assets/456/image"));
            assertTrue(body.contains("\"percent\":100"));
            assertFalse(body.contains("userId"));
            context.publishEvent(done);
            assertEquals(body, response.getContentAsString());
        } finally {
            UserHolder.removeUser();
        }
    }
}
