package com.hmdp.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class ShopReviewDTO {
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, type = "integer", minimum = "1", maximum = "5")
    private BigDecimal score;
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "去除首尾空白后须为1到255个字符")
    private String content;
}
