package com.hmdp.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.dto.ShopReviewDTO;
import com.hmdp.entity.Shop;
import com.hmdp.entity.ShopReview;
import com.hmdp.entity.User;
import com.hmdp.mapper.ShopReviewMapper;
import com.hmdp.service.IShopReviewService;
import com.hmdp.service.IShopService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ShopReviewServiceImpl extends ServiceImpl<ShopReviewMapper, ShopReview> implements IShopReviewService {

    @Resource
    private IShopService shopService;

    @Resource
    private IUserService userService;

    @Override
    public Result queryReviews(Long shopId, Integer current) {
        if (shopId == null || shopId <= 0) {
            return Result.fail("参数错误");
        }
        if (current == null || current < 1) {
            return Result.fail("页码不合法");
        }
        if (shopService.getById(shopId) == null) {
            return Result.fail("商铺不存在");
        }
        Page<ShopReview> page = query()
                .eq("shop_id", shopId)
                .orderByDesc("create_time", "id")
                .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
        List<ShopReview> reviews = page.getRecords();
        if (!reviews.isEmpty()) {
            List<Long> userIds = reviews.stream().map(ShopReview::getUserId).distinct()
                    .collect(Collectors.toList());
            Map<Long, User> users = userService.query()
                    .select("id", "nick_name", "icon")
                    .in("id", userIds)
                    .list().stream().collect(Collectors.toMap(User::getId, Function.identity()));
            for (ShopReview review : reviews) {
                User author = users.get(review.getUserId());
                review.setNickName(author == null ? "已注销用户" : author.getNickName());
                review.setIcon(author == null || author.getIcon() == null ? "" : author.getIcon());
            }
        }
        return Result.ok(reviews, page.getTotal());
    }

    @Override
    @Transactional
    public Result publishReview(Long shopId, ShopReviewDTO dto) {
        if (shopId == null || shopId <= 0 || dto == null) {
            return Result.fail("参数错误");
        }
        BigDecimal score = dto.getScore();
        if (score == null || score.compareTo(BigDecimal.ONE) < 0
                || score.compareTo(BigDecimal.valueOf(5)) > 0 || score.stripTrailingZeros().scale() > 0) {
            return Result.fail("评分必须是1到5的整数");
        }
        String content = StrUtil.trim(dto.getContent());
        if (StrUtil.isBlank(content) || content.codePointCount(0, content.length()) > 255) {
            return Result.fail("评价内容须为1到255个字符");
        }
        // 串行处理同一家店的评价，后一个事务从前一个事务提交的评分开始。
        Shop shop = shopService.query().select("id", "score", "comments").eq("id", shopId).last("FOR UPDATE").one();
        if (shop == null) {
            return Result.fail("商铺不存在");
        }
        int stars = score.intValueExact();
        ShopReview review = new ShopReview()
                .setShopId(shopId)
                .setUserId(UserHolder.getUser().getId())
                .setScore(stars)
                .setContent(content);
        if (!save(review)) {
            return Result.fail("发布评价失败");
        }
        // score 以十分之一分存储，例如 45 与 30 的平均值四舍五入为 38。
        int newScore = stars * 10;
        if (shop.getScore() != null && shop.getScore() > 0) {
            newScore = (shop.getScore() + newScore + 1) / 2;
        }
        int comments = shop.getComments() == null ? 0 : shop.getComments();
        shop.setScore(newScore).setComments(Math.incrementExact(comments));
        if (!shopService.update(shop).getSuccess()) {
            throw new IllegalStateException("更新店铺评价统计失败");
        }
        return Result.ok(review.getId());
    }
}
