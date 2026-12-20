package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.RechargeDTO;
import com.aicreationcredits.service.RechargeService;
import com.aicreationcredits.vo.RechargeOrderVO;
import com.aicreationcredits.vo.RechargeOrderVO.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.aicreationcredits.constants.SystemConstants.*;

@RestController
@RequestMapping("/recharges")
@RequiredArgsConstructor
public class RechargeController {

    private final RechargeService rechargeService;

    @PostMapping
    public Result<Created> create(@RequestBody RechargeDTO dto) {
        return rechargeService.create(dto);
    }

    @PostMapping("/{orderId}/pay")
    public Result<Payment> pay(@PathVariable String orderId) {
        return rechargeService.pay(orderId);
    }

    @GetMapping("/{orderId}")
    public Result<RechargeOrderVO> detail(@PathVariable String orderId) {
        return rechargeService.detail(orderId);
    }

    @GetMapping
    public Result<List<RechargeOrderVO>> list(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = DEFAULT_CURRENT_PARAM) int current,
            @RequestParam(defaultValue = DEFAULT_HISTORY_SIZE_PARAM) int size) {
        return rechargeService.list(type, status, current, size);
    }

    @PostMapping("/{orderId}/cancel")
    public Result<Cancellation> cancel(@PathVariable String orderId) {
        return rechargeService.cancel(orderId);
    }

    @PostMapping("/{orderId}/refund")
    public Result<Refund> refund(@PathVariable String orderId) {
        return rechargeService.refund(orderId);
    }
}
