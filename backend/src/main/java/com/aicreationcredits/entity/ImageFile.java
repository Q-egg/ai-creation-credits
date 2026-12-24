package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_image_file")
public class ImageFile {

    @TableId(type = IdType.INPUT)
    private Long id;
    private Long userId;
    private Long taskId;
    private Integer outputNo;
    private boolean purged;
    private String objectKey;
    private Long storageId;
    private LocalDateTime expiresAt;
    private LocalDateTime createTime;
}
