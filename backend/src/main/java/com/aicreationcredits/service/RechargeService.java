package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.RechargeDTO;
import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.vo.RechargeOrderVO;
import com.aicreationcredits.vo.RechargeOrderVO.*;

import java.util.List;

public interface RechargeService {

    Result<Created> create(RechargeDTO dto);

    Result<Payment> pay(String orderId);

    Result<RechargeOrderVO> detail(String orderId);

    Result<List<RechargeOrderVO>> list(String type, String status, int current, int size);

    Result<Cancellation> cancel(String orderId);

    Result<Refund> refund(String orderId);

    Result<?> manageOrder(String orderId, boolean refund);

    void activate(MembershipPeriod period);
}
