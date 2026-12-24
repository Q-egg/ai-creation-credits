package com.aicreationcredits.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface PostSearchMapper {
    @Data
    class Document {
        private long id;
        private long version;
        private String title;
        private String body;
        private String topics;
        private String author;
        private String prompts;
    }

    List<Document> pending();
    void indexed(@Param("docs") List<Document> docs);
    void rebuild();
}
