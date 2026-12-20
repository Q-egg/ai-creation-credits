package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.ImageResponse;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.StudioContentDTO;
import com.aicreationcredits.vo.ContentReactionVO;
import com.aicreationcredits.service.StudioContentService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/content")
@RequiredArgsConstructor
public class StudioContentController {
    private final StudioContentService content;

    @GetMapping("/public")
    public Result<List<StudioContentDTO>> published() {
        return content.list(false);
    }

    @GetMapping("/public/reactions")
    public Result<List<ContentReactionVO>> reactions() {
        return content.reactions();
    }

    @PutMapping("/{id}/reactions")
    public Result<ContentReactionVO> react(@PathVariable long id, @RequestParam String kind,
                                           @RequestParam boolean active) {
        return content.react(id, kind, active);
    }

    @GetMapping("/public/inspirations")
    public Result<List<StudioContentDTO>> inspirations(@RequestParam(required = false) String after) {
        return content.inspirations(after);
    }

    @GetMapping("/public/images/{kind}/{id}")
    public ResponseEntity<Resource> image(@PathVariable String kind, @PathVariable long id) {
        return ImageResponse.preview(content.picture(kind, id));
    }
}
