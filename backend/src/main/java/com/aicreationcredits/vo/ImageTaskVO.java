package com.aicreationcredits.vo;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.entity.ImageTask;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Value;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.ImageTaskConstants.*;

@Getter
@JsonInclude(JsonInclude.Include.ALWAYS)
public class ImageTaskVO {

    private final String taskId;
    private final String projectId;
    private final String messageTaskId;
    private final Integer status;
    private final Integer complexityLevel;
    private final Integer costPoints;
    private final Integer imageCount;

    public ImageTaskVO(ImageTask task) {
        taskId = task.getId().toString();
        projectId = Objects.toString(task.getProjectId(), null);
        messageTaskId = task.messageId().toString();
        status = task.getStatus() == TASK_SETTLING ? TASK_RUNNING : task.getStatus();
        complexityLevel = task.getComplexityLevel();
        costPoints = task.getCostPoints();
        imageCount = task.getImageCount();
    }

    @Value
    public static class Image {
        String assetId;
        String taskId;
        String imageUrl;
        boolean deleted;

        public Image(ImageFile file) {
            assetId = file.getId().toString();
            taskId = file.getTaskId().toString();
            deleted = file.isPurged();
            imageUrl = deleted ? null : "/api/assets/" + assetId + "/image";
        }
    }

    @Getter
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public abstract static class Content extends ImageTaskVO {
        private final String prompt;
        private final String title;
        private final String modelCode;
        private final String aspectRatio;
        private final String quality;
        private final List<String> referenceFileIds;
        private final List<Image> images;
        private final String failureReason;
        private final String createTime;
        private final String finishTime;

        protected Content(ImageTask task, ImageTask original, List<Image> images) {
            super(task);
            prompt = original.getPrompt();
            title = original.getTitle();
            modelCode = original.getModelCode();
            quality = original.getQuality();
            aspectRatio = original.getAspectRatio();
            referenceFileIds = original.getReferenceFileIds().stream().map(String::valueOf).collect(Collectors.toList());
            this.images = images;
            failureReason = task.getFailureReason();
            createTime = original.getCreateTime().toInstant(ZoneOffset.UTC).toString();
            finishTime = task.getFinishTime() == null ? null : task.getFinishTime().toInstant(ZoneOffset.UTC).toString();
        }
    }

    @Getter
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public static class Detail extends Content {
        private final int referencePoints;
        private final int deductedPoints;
        private final int releasedPoints;
        private final String imageUrl;

        private final int processed;
        private final String stage;
        private final long version;

        public Detail(ImageTask task, List<Image> images, int received) {
            super(task, task, images);
            int state = task.getStatus();
            stage = state == TASK_QUEUED ? "queued" : state == TASK_RUNNING ? "generating"
                    : state == TASK_SETTLING ? "receiving" : "settled";
            processed = state == TASK_SETTLING ? received : images.size();
            version = ImageTaskProgressVO.version(task.getWorkVersion(), state, processed);
            referencePoints = task.getReferencePoints();
            deductedPoints = task.getDeductedPoints();
            releasedPoints = getStatus() <= TASK_RUNNING ? 0 : task.getCostPoints() - deductedPoints;
            imageUrl = images.isEmpty() || images.get(0).isDeleted() ? null : "/api/image-tasks/" + task.getId() + "/image";
        }
    }

    @Getter
    public static class History extends Result<List<Message>> {
        private final long imageTotal;

        public History(List<Message> messages, long total, long imageTotal) {
            super(true, null, messages, total);
            this.imageTotal = imageTotal;
        }
    }

    @Getter
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public static class Message extends Content {
        private final int messageStatus;
        private final int targetCount;
        private final int messageDeductedPoints;

        public Message(List<ImageTask> attempts, List<Image> images) {
            super(attempts.get(attempts.size() - 1), attempts.get(0), images);
            targetCount = attempts.get(0).getImageCount();
            messageDeductedPoints = attempts.stream().mapToInt(ImageTask::getDeductedPoints).sum();
            if (getStatus() <= TASK_RUNNING || images.isEmpty()) {
                messageStatus = getStatus();
            } else {
                messageStatus = images.size() == targetCount ? TASK_SUCCEEDED : TASK_PARTIAL;
            }
        }

        public String getImageUrl() {
            return getImages().stream().filter(image -> !image.isDeleted()).map(Image::getImageUrl)
                    .findFirst().orElse(null);
        }
    }
}
