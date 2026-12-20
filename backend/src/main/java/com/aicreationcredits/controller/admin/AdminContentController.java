package com.aicreationcredits.controller.admin;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.StudioContentDTO;
import com.aicreationcredits.service.StudioContentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/content")
@RequiredArgsConstructor
public class AdminContentController {
    private final StudioContentService content;

    @GetMapping("/manage")
    public Result<List<StudioContentDTO>> manage() {
        return content.list(true);
    }

    @PostMapping
    public Result<String> create(@RequestBody StudioContentDTO item) {
        return content.save(null, item);
    }

    @PutMapping("/{id}")
    public Result<String> edit(@PathVariable long id, @RequestBody StudioContentDTO item) {
        return content.save(id, item);
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable long id) {
        return content.delete(id);
    }
}
