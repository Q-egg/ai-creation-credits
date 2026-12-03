package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.dto.ShopReviewDTO;
import com.hmdp.service.IShopReviewService;
import com.hmdp.utils.UserHolder;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

@RestController
@RequestMapping("/shop/{shopId}/reviews")
public class ShopReviewController {

    @Resource
    private IShopReviewService shopReviewService;

    @SecurityRequirements
    @GetMapping
    public Result queryReviews(@PathVariable("shopId") Long shopId,
                               @RequestParam(value = "current", defaultValue = "1") Integer current) {
        return shopReviewService.queryReviews(shopId, current);
    }

    @PostMapping
    public ResponseEntity<Result> publishReview(@PathVariable("shopId") Long shopId,
                                                @RequestBody ShopReviewDTO review) {
        if (UserHolder.getUser() == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Result.fail("请先登录"));
        }
        return ResponseEntity.ok(shopReviewService.publishReview(shopId, review));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public Result invalidRequest() {
        return Result.fail("参数错误");
    }
}
