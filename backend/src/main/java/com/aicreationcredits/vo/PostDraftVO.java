package com.aicreationcredits.vo;

import com.aicreationcredits.dto.PostDTO;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class PostDraftVO {
    private String id;
    private int revision;
    private LocalDateTime updatedAt;
    private PostDTO content;
    @JsonIgnore private String document;
}
