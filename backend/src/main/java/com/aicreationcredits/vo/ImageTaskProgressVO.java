package com.aicreationcredits.vo;

import com.aicreationcredits.entity.ImageTask;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Value;

import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.*;

@Value
public class ImageTaskProgressVO {
    @JsonIgnore long userId;
    String taskId;
    int status;
    String stage;
    int imageCount;
    int processed;
    @JsonIgnore List<ImageTaskVO.Image> images;
    long version;

    // 每个租约最多 4 张图，版本内依次是排队、生成、接收 0..4、结算。
    public static long version(long workVersion, int state, int processed) {
        int step = state == TASK_QUEUED ? 0 : state == TASK_RUNNING ? 1 : state == TASK_SETTLING ? 2 + processed : 9;
        return workVersion * 10 + step;
    }

    public static ImageTaskProgressVO snapshot(long userId, ImageTaskVO.Detail task) {
        return new ImageTaskProgressVO(userId, task.getTaskId(), task.getStatus(), task.getStage(),
                task.getImageCount(), task.getProcessed(), task.getImages(), task.getVersion());
    }

    public static ImageTaskProgressVO running(ImageTask task) {
        return new ImageTaskProgressVO(task.getUserId(), task.getId().toString(), TASK_RUNNING,
                "generating", task.getImageCount(), 0, List.of(), version(task.getWorkVersion(), TASK_RUNNING, 0));
    }

    public static ImageTaskProgressVO receiving(ImageTask task, int processed) {
        return new ImageTaskProgressVO(task.getUserId(), task.getId().toString(), TASK_RUNNING,
                "receiving", task.getImageCount(), processed, List.of(), version(task.getWorkVersion(), TASK_SETTLING, processed));
    }

    // 百炼没有返回绘制百分比。这里只计已接收的成品，事务提交前不能报 100%。
    public Integer getPercent() {
        if (status == TASK_SUCCEEDED) return 100;
        if (status == TASK_PARTIAL) return processed * 100 / imageCount;
        if ("receiving".equals(stage)) return Math.min(99, processed * 100 / imageCount);
        return null;
    }
}
