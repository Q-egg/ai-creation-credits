package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.StudioContentDTO;
import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.mapper.CreditActivityMapper;
import com.aicreationcredits.mapper.StudioContentMapper;
import com.aicreationcredits.utils.ImageFormat;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.aicreationcredits.vo.ContentReactionVO;
import com.aicreationcredits.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.CATEGORIES;
import static com.aicreationcredits.constants.ImageTaskConstants.PROMPT_MAX_LENGTH;
import static com.aicreationcredits.utils.IdUtils.parsePositiveId;

@Service
@RequiredArgsConstructor
public class StudioContentService {
    private static final String ADMIN_REQUIRED = "仅活动管理员可操作";
    private final StudioContentMapper mapper;
    private final CreditActivityMapper activities;
    private final ICreditsService credits;
    private final AdminLog log;

    public Result<List<StudioContentDTO>> list(boolean admin) {
        if (admin && !credits.isActivityAdmin()) return Result.fail(ADMIN_REQUIRED);
        return Result.ok(mapper.list(admin, false));
    }

    public Result<List<ContentReactionVO>> reactions() {
        Long userId = UserHolder.getUser() == null ? null : UserHolder.getUser().getId();
        return Result.ok(mapper.reactions(userId, null));
    }

    @Transactional
    public Result<ContentReactionVO> react(long id, String kind, boolean active) {
        if (!"LIKE".equals(kind) && !"SAVE".equals(kind)) return Result.fail("请选择点赞或收藏");
        StudioContentDTO work = mapper.lock(id);
        if (work == null || !Boolean.TRUE.equals(work.getEnabled()) || !"TEMPLATE".equals(work.getKind())) {
            return Result.fail("作品不存在或已下架");
        }
        long userId = UserHolder.getUser().getId();
        if (active) mapper.react(userId, id, kind);
        else mapper.undo(userId, id, kind);
        return Result.ok(mapper.reactions(userId, id).get(0));
    }

    public Result<List<StudioContentDTO>> inspirations(String after) {
        List<StudioContentDTO> templates = mapper.list(false, true);
        int start = 0;
        for (int i = 0; i < templates.size(); i++) {
            if (templates.get(i).getId().equals(after)) {
                start = i + 1;
                break;
            }
        }
        List<StudioContentDTO> result = new ArrayList<>();
        for (int i = 0; i < Math.min(4, templates.size()); i++) {
            result.add(templates.get((start + i) % templates.size()));
        }
        return Result.ok(result);
    }

    @Transactional
    public Result<String> save(Long id, StudioContentDTO item) {
        if (!credits.isActivityAdmin()) return Result.fail(ADMIN_REQUIRED);
        StudioContentDTO current = id == null ? null : mapper.lock(id);
        if (id != null && current == null) return Result.fail("内容已删除");
        if (current != null && !current.getKind().equals(item.getKind())) return Result.fail("不可变更内容类型");
        boolean banner = "BANNER".equals(item.getKind());
        boolean template = "TEMPLATE".equals(item.getKind());
        if (!(banner && current != null || template || "GUIDE".equals(item.getKind()))) {
            return Result.fail("内容类型无效");
        }
        if (item.getEnabled() == null || item.getSortOrder() == null || item.getSortOrder() < 0) {
            return Result.fail("请指定发布状态及非负排序值");
        }
        String title = item.getTitle() == null ? "" : item.getTitle().strip();
        String body = item.getBody() == null ? "" : item.getBody().strip();
        if (title.isEmpty() || title.codePointCount(0, title.length()) > 80) return Result.fail("标题须为 1–80 字");
        int limit = template ? PROMPT_MAX_LENGTH : banner ? 240 : 4000;
        if (body.isEmpty() || body.codePointCount(0, body.length()) > limit) {
            return Result.fail("正文须为 1–" + limit + " 字");
        }
        item.setTitle(title);
        item.setBody(body);
        if (template && (item.getCategory() == null || !CATEGORIES.contains(item.getCategory()))) {
            return Result.fail("请选择灵感分类");
        }
        if (!template) item.setCategory(null);
        if (!banner) item.setActivityId(null);
        if (banner && item.getEnabled()) {
            Long activityId = parsePositiveId(item.getActivityId());
            CreditActivity activity = activityId == null ? null : activities.lockActivity(activityId, false);
            if (activity == null || !Integer.valueOf(1).equals(activity.getStatus())) {
                return Result.fail("请选择已上架的活动");
            }
            item.setActivityId(activityId.toString());
        } else if (banner && item.getActivityId() != null && parsePositiveId(item.getActivityId()) == null) {
            return Result.fail("活动编号无效");
        }

        byte[] image = item.getCoverImage();
        if (template && (image == null ? current == null || current.getImageUrl() == null : image.length == 0)) {
            return Result.fail("请上传灵感配图");
        }
        if (!template && !banner && image != null) return Result.fail("教程无需上传图片");
        String format = image == null ? null : ImageFormat.coverFormat(image);
        if (image != null && format == null) return Result.fail(ImageFormat.COVER_ERROR);
        if (id == null) {
            mapper.insert(item, format);
            log.record("新增内容", item.getId(), item.getKind() + " " + title);
            return Result.ok(item.getId());
        }
        mapper.update(id, item, format);
        log.record("编辑内容", id, item.getKind() + " " + title + (item.getEnabled() ? " 已上架" : " 已下架"));
        return Result.ok(id.toString());
    }

    public Result<Void> delete(long id) {
        if (!credits.isActivityAdmin()) return Result.fail(ADMIN_REQUIRED);
        if (mapper.delete(id) != 1) return Result.fail("内容不存在或不可删除");
        log.record("删除内容", id, "");
        return Result.ok();
    }

    public ImageDownloadVO picture(String kind, long id) {
        if (!"activity".equals(kind) && !"content".equals(kind)) return null;
        StudioContentMapper.Picture image = mapper.picture(id, "activity".equals(kind), credits.isActivityAdmin());
        if (image == null) return null;
        return new ImageDownloadVO(new ByteArrayResource(image.getBytes()), image.getBytes().length,
                "image/" + image.getFormat(), id + "." + image.getFormat());
    }
}
