package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_credit_seckill_activity")
public class CreditSeckillActivity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long activityId;  // 对应 CreditActivity.id
    private Integer totalStock;
    private Integer stock;
    private LocalDateTime beginTime;
    private LocalDateTime endTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}