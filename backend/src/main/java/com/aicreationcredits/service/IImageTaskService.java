package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ImageTaskDTO;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.vo.ImageEstimateVO;
import com.aicreationcredits.vo.ImageTaskVO;
import com.baomidou.mybatisplus.extension.service.IService;
import java.util.List;

public interface IImageTaskService extends IService<ImageTask> {

    Result<ImageEstimateVO> estimate(ImageTaskDTO dto);

    Result<ImageTaskVO> submitImageTask(ImageTaskDTO dto, String action, String sourceTaskId);

    Result<ImageTaskVO.Detail> queryImageTask(String taskId);

    Result<ImageTaskVO.Detail> detail(long userId, long taskId);

    Result<Void> cancelQueuedTask(String taskId);

    Result<List<ImageTaskVO.Message>> queryImageHistory(String projectId, String sort, int current, int size);
}
