package com.hmdp.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

@Data
@Accessors(chain = true)
@TableName("tb_shop_review")
public class ShopReview {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long shopId;
    private Long userId;
    private Integer score;
    private String content;
    private LocalDateTime createTime;

    @TableField(exist = false)
    private String nickName;

    @TableField(exist = false)
    private String icon;
}
