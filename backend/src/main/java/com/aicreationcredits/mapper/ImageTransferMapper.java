package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.ImageTransfer;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ImageTransferMapper {
    int insert(ImageTransfer transfer);

    List<ImageTransfer> list(@Param("taskId") long taskId);

    int save(@Param("part") ImageTransfer part, @Param("version") long version);

    int closePending(@Param("taskId") long taskId);
}
