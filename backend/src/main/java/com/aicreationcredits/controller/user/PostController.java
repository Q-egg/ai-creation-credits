package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.ImageResponse;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.service.community.CommunityImages;
import com.aicreationcredits.service.community.PostService;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.PostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletResponse;
import java.util.UUID;

@RestController
@RequestMapping("/community")
@RequiredArgsConstructor
public class PostController {
    private final PostService posts;
    private final CommunityImages images;

    @GetMapping("/public/posts/{id}")
    public Result<PostVO> detail(@PathVariable long id, @CookieValue(value = "zxVisitor", defaultValue = "") String visitor,
                                 HttpServletResponse response) {
        if (UserHolder.getUser() == null) {
            // 每次打开续期，保证同一个自然日内的后续访问不因上一次过期而重复计数。
            if (!visitor.matches("[a-f0-9]{32}")) visitor = UUID.randomUUID().toString().replace("-", "");
            Cookie cookie = new Cookie("zxVisitor", visitor);
            cookie.setPath("/");
            cookie.setMaxAge(86400);
            cookie.setHttpOnly(true);
            response.addCookie(cookie);
        }
        return Result.ok(posts.detail(id, visitor));
    }

    @GetMapping("/public/images/{id}")
    public ResponseEntity<Resource> preview(@PathVariable long id, @RequestParam(defaultValue = "false") boolean thumb) {
        return ImageResponse.preview(images.image(id, false, thumb));
    }

    @GetMapping("/public/images/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable long id) {
        return ImageResponse.download(images.image(id, true, false));
    }

    @PutMapping("/posts/{id}/reactions")
    public Result<PostVO> react(@PathVariable long id, @RequestParam String kind, @RequestParam boolean active) {
        return Result.ok(posts.react(id, kind, active));
    }

    @GetMapping("/posts/{id}/stats")
    public Result<PostVO.Stats> stats(@PathVariable long id) {
        return Result.ok(posts.stats(id));
    }
}
