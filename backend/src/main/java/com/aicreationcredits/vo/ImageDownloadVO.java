package com.aicreationcredits.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import org.springframework.core.io.Resource;

/**
 * 图片下载载荷：文件流、大小、类型与建议文件名，HTTP 响应头由控制器组装。
 */
@Data
@AllArgsConstructor
public class ImageDownloadVO {
    private Resource resource;
    private long contentLength;
    private String contentType;
    private String fileName;
}
