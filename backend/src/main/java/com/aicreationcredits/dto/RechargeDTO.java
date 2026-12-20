package com.aicreationcredits.dto;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

@Data
public class RechargeDTO {

    // 充值类型
    private String type;

    // 会员套餐编码
    private String planCode;

    // 普通充值点数
    private Integer points;

    // 客户端请求ID 接口幂等性，防止因网络超时等原因重复下单
    private String requestId;

    // 禁止 Jackson 把小数截断后作为整数下单。
    @JsonSetter("points")
    public void readPoints(JsonNode value) {
        if (value != null && !value.isNull()) {
            points = value.isInt() ? value.intValue() : 0;
        }
    }
}