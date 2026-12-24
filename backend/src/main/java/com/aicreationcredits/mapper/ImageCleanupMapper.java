package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.ImageCleanup;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ImageCleanupMapper {
    int enqueue(@Param("bucket") String bucket, @Param("key") String key, @Param("source") String source,
                @Param("hash") String hash, @Param("etag") String etag);

    boolean referenced(@Param("key") String key);

    List<ImageCleanup> due(@Param("bucket") String bucket);

    int claim(ImageCleanup candidate);

    int discard(ImageCleanup candidate);

    int cancelUpload(@Param("bucket") String bucket, @Param("key") String key, @Param("source") String source);
}
