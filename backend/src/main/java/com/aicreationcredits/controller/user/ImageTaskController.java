package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.ImageResponse;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ImageTaskDTO;
import com.aicreationcredits.service.IImageTaskService;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.service.ImageTaskStreams;
import com.aicreationcredits.vo.ImageEstimateVO;
import com.aicreationcredits.vo.ImageTaskVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static com.aicreationcredits.constants.SystemConstants.DEFAULT_CURRENT_PARAM;
import static com.aicreationcredits.constants.SystemConstants.DEFAULT_HISTORY_SIZE_PARAM;
import static com.aicreationcredits.constants.SystemConstants.DEFAULT_SORT;

@RestController
@RequestMapping("/image-tasks")
@RequiredArgsConstructor
public class ImageTaskController {

    private final IImageTaskService imageTaskService;
    private final ImageFileService files;
    private final ImageTaskStreams streams;

    @PostMapping("/estimate")
    public Result<ImageEstimateVO> estimate(@RequestBody ImageTaskDTO dto) {
        return imageTaskService.estimate(dto);
    }

    @PostMapping
    public Result<ImageTaskVO> submitImageTask(@RequestBody ImageTaskDTO imageTaskDTO) {
        return imageTaskService.submitImageTask(imageTaskDTO, "CREATE", null);
    }

    @PostMapping("/{taskId}/retry")
    public Result<ImageTaskVO> retryImageTask(@PathVariable String taskId, @RequestBody ImageTaskDTO dto) {
        return imageTaskService.submitImageTask(dto, "RETRY", taskId);
    }

    @PostMapping("/{taskId}/regenerate")
    public Result<ImageTaskVO> regenerate(@PathVariable String taskId, @RequestBody ImageTaskDTO dto) {
        return imageTaskService.submitImageTask(dto, "REGENERATE", taskId);
    }

    @PostMapping("/{taskId}/cancel")
    public Result<Void> cancel(@PathVariable String taskId) {
        return imageTaskService.cancelQueuedTask(taskId);
    }

    @GetMapping("/{taskId}")
    public Result<ImageTaskVO.Detail> queryImageTask(@PathVariable String taskId) {
        return imageTaskService.queryImageTask(taskId);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Void> connectionLimit(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatus()).build();
    }

    @GetMapping(value = "/{taskId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(@PathVariable String taskId) {
        SseEmitter emitter = streams.subscribe(taskId);
        if (emitter == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("X-Accel-Buffering", "no")
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(emitter);
    }

    @GetMapping("/{taskId}/image")
    public ResponseEntity<Resource> readImage(@PathVariable long taskId) {
        return ImageResponse.preview(files.loadImage(taskId, ImageFileService.Scope.TASK_FIRST));
    }

    @GetMapping("/{taskId}/download")
    public ResponseEntity<Resource> downloadImage(@PathVariable long taskId) {
        return ImageResponse.download(files.loadImage(taskId, ImageFileService.Scope.TASK_FIRST));
    }

    @GetMapping
    public Result<List<ImageTaskVO.Message>> queryImageHistory(
            @RequestParam(required = false) String projectId,
            @RequestParam(defaultValue = DEFAULT_SORT) String sort,
            @RequestParam(defaultValue = DEFAULT_CURRENT_PARAM) int current,
            @RequestParam(defaultValue = DEFAULT_HISTORY_SIZE_PARAM) int size) {
        return imageTaskService.queryImageHistory(projectId, sort, current, size);
    }
}
