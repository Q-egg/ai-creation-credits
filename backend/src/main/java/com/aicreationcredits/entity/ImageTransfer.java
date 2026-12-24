package com.aicreationcredits.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ImageTransfer {
    public static final int PENDING = 0;
    public static final int UPLOADING = 1;
    public static final int SAVED = 2;
    public static final int EXPIRED = 3;

    private Long taskId;
    private int sourceNo;
    private Long fileId;
    private int status;
    private String objectKey;
    private String contentHash;
    private int attempts;
    private LocalDateTime nextRetryTime;
    private String failureReason;

    public String source() {
        return taskId + "-" + sourceNo;
    }

    public ImageFile output(long userId, int number) {
        ImageFile file = new ImageFile();
        file.setUserId(userId);
        file.setTaskId(taskId);
        file.setOutputNo(number);
        file.setId(number == 1 ? taskId : fileId);
        if (!fileId.equals(file.getId())) file.setStorageId(fileId);
        file.setObjectKey(objectKey);
        return file;
    }
}
