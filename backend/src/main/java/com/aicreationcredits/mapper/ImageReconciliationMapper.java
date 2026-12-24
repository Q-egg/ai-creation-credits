package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.ImageTask;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ImageReconciliationMapper {
    List<ImageTask> missingReleases();

    boolean canRelease(@Param("task") ImageTask task);

    int clearReport();

    int rebuildReport();
}
