package com.hmdp.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.hmdp.dto.Result;
import com.hmdp.dto.ShopReviewDTO;
import com.hmdp.entity.ShopReview;

public interface IShopReviewService extends IService<ShopReview> {

    Result queryReviews(Long shopId, Integer current);

    Result publishReview(Long shopId, ShopReviewDTO review);
}
