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

    public static ImageTaskProgressVO running(ImageTask task) {
        return new ImageTaskProgressVO(task.getUserId(), task.getId().toString(), TASK_RUNNING,
                "generating", task.getImageCount(), 0, List.of());
    }

    public static ImageTaskProgressVO receiving(ImageTask task, int processed) {
        return new ImageTaskProgressVO(task.getUserId(), task.getId().toString(), TASK_RUNNING,
                "receiving", task.getImageCount(), processed, List.of());
    }

    // 百炼没有返回绘制百分比。这里只计已接收的成品，事务提交前不能报 100%。
    public Integer getPercent() {
        if (status == TASK_SUCCEEDED) return 100;
        if (status == TASK_PARTIAL) return processed * 100 / imageCount;
        if ("receiving".equals(stage)) return Math.min(99, processed * 100 / imageCount);
        return null;
    }
}
