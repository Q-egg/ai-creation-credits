package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.PostDTO;
import com.aicreationcredits.service.community.PublishingService;
import com.aicreationcredits.vo.PostDraftVO;
import com.aicreationcredits.vo.PostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/community")
@RequiredArgsConstructor
public class PublishingController {
    private final PublishingService publishing;

    @PostMapping("/posts")
    public Result<String> publish(@RequestBody PostDTO form) {
        return Result.ok(publishing.publish(null, form));
    }

    @PutMapping("/posts/{id}")
    public Result<String> edit(@PathVariable long id, @RequestBody PostDTO form) {
        return Result.ok(publishing.publish(id, form));
    }

    @DeleteMapping("/posts/{id}")
    public Result<Void> delete(@PathVariable long id) {
        publishing.delete(id);
        return Result.ok();
    }

    @GetMapping("/assets/{id}/posts")
    public Result<List<PostVO>> links(@PathVariable long id) {
        return Result.ok(publishing.links(id));
    }

    @PutMapping("/pins")
    public Result<Void> reorder(@RequestBody List<String> ids) {
        publishing.reorder(ids);
        return Result.ok();
    }

    @GetMapping("/drafts")
    public Result<List<PostDraftVO>> drafts() {
        return Result.ok(publishing.drafts());
    }

    @PutMapping("/drafts")
    public Result<PostDraftVO> saveDraft(@RequestBody PostDTO form) {
        return Result.ok(publishing.saveDraft(form));
    }

    @DeleteMapping("/drafts")
    public Result<Void> deleteDrafts(@RequestBody List<String> ids) {
        publishing.deleteDrafts(ids);
        return Result.ok();
    }
}
