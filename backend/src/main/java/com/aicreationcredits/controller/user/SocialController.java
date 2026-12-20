package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.VisibilityDTO;
import com.aicreationcredits.service.community.SocialService;
import com.aicreationcredits.vo.ProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/community")
@RequiredArgsConstructor
public class SocialController {
    private final SocialService social;

    @GetMapping("/public/users/{id}")
    public Result<ProfileVO> profile(@PathVariable long id) {
        return Result.ok(social.profile(id));
    }

    @GetMapping("/public/users")
    public Result<List<ProfileVO>> search(@RequestParam String keyword,
                                           @RequestParam(defaultValue = "1") int current,
                                           @RequestParam(defaultValue = "20") int size) {
        return Result.ok(social.people(0, "SEARCH", keyword, current, size));
    }

    @GetMapping("/users/{id}/people")
    public Result<List<ProfileVO>> people(@PathVariable long id, @RequestParam String kind,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(defaultValue = "1") int current,
                                           @RequestParam(defaultValue = "50") int size) {
        return Result.ok(social.people(id, kind, keyword, current, size));
    }

    @PutMapping("/users/{id}/follow")
    public Result<ProfileVO> follow(@PathVariable long id, @RequestParam boolean active) {
        return Result.ok(social.follow(id, active));
    }

    @PutMapping("/users/{id}/block")
    public Result<Void> block(@PathVariable long id, @RequestParam boolean active) {
        social.block(id, active);
        return Result.ok();
    }

    @PutMapping("/users/{id}/seen")
    public Result<Void> seen(@PathVariable long id) {
        social.seen(id);
        return Result.ok();
    }

    @GetMapping("/privacy")
    public Result<Map<String, VisibilityDTO>> privacy() {
        return Result.ok(social.privacy());
    }

    @GetMapping("/privacy/{kind}/excluded")
    public Result<List<ProfileVO>> excluded(@PathVariable String kind) {
        return Result.ok(social.excludedPeople(kind));
    }

    @PutMapping("/privacy/{kind}")
    public Result<Void> privacy(@PathVariable String kind, @RequestBody VisibilityDTO rule) {
        social.updatePrivacy(kind, rule);
        return Result.ok();
    }
}
