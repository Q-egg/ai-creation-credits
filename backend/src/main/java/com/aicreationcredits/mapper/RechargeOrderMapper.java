package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.RechargeOrder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface RechargeOrderMapper extends BaseMapper<RechargeOrder> {

    List<RechargeOrder> queryOrders(Page<RechargeOrder> page, @Param("userId") long userId,
                                   @Param("id") Long id, @Param("type") String type,
                                   @Param("status") String status);
}
