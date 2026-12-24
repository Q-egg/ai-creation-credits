package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.FeedQuery;
import com.aicreationcredits.service.community.FeedService;
import com.aicreationcredits.vo.PostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/community")
@RequiredArgsConstructor
public class FeedController {
    private final FeedService feed;

    @GetMapping("/public/feed")
    public Result<List<PostVO>> list(FeedQuery query, @CookieValue(value = "zxVisitor", defaultValue = "") String visitor) {
        return Result.ok(feed.list(query, visitor));
    }

    @GetMapping("/public/search")
    public Result<Map<String, List<String>>> suggestions() {
        return Result.ok(feed.suggestions());
    }

    @PutMapping("/search")
    public Result<Void> remember(@RequestParam String keyword) {
        feed.remember(keyword);
        return Result.ok();
    }

    @DeleteMapping("/search")
    public Result<Void> forget(@RequestParam(required = false) String keyword) {
        feed.forget(keyword);
        return Result.ok();
    }
}
