package com.aicreationcredits.service.community;

import com.aicreationcredits.dto.PostDTO;
import com.aicreationcredits.mapper.DraftMapper;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.PostMapper;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.vo.PostDraftVO;
import com.aicreationcredits.vo.PostVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.ImageTaskConstants.CATEGORIES;
import static com.aicreationcredits.constants.ImageTaskConstants.PROMPT_MAX_LENGTH;
import static com.aicreationcredits.exception.CommunityException.id;
import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class PublishingService {
    private static final int MAX_DRAFTS = 100;
    private final UserMapper users;
    private final PostMapper posts;
    private final ImageFileMapper files;
    private final DraftMapper drafts;
    private final ObjectMapper json;
    private final SocialService social;
    private final InboxEvents events;

    private static String clean(String text, int limit, String field) {
        String value = text == null ? "" : text.strip();
        require(value.codePointCount(0, value.length()) <= limit, field + "最多 " + limit + " 字");
        return value;
    }

    private List<Long> validate(PostDTO form, boolean publishing, List<Long> previous) {
        form.setTitle(clean(form.getTitle(), 20, "标题"));
        form.setBody(clean(form.getBody(), 1000, "正文"));
        String topics = clean(form.getTopics(), 400, "话题").replaceAll("[#＃\\s]+", " ").strip();
        require(topics.split(" ").length <= 10, "最多添加 10 个话题");
        form.setTopics(topics);
        if (publishing) {
            require(!form.getTitle().isBlank(), "请填写标题");
            require(form.getCategory() != null && CATEGORIES.contains(form.getCategory()), "请选择作品分类");
        } else {
            form.setCategory(clean(form.getCategory(), 16, "分类"));
        }
        if (!form.isShowPrompt()) form.setAllowRemix(false);
        social.validateVisibility(form, previous);
        require(form.getImages() != null && form.getImages().size() <= 10
                && (!publishing || !form.getImages().isEmpty()), "发布请选择 1～10 张图片");
        List<Long> ids = new ArrayList<>();
        for (PostDTO.Picture image : form.getImages()) {
            require(image != null, "请检查所选图片");
            long asset = id(image.getAssetId());
            require(!ids.contains(asset), "同一篇不能重复添加图片");
            ids.add(asset);
            image.setAssetId(Long.toString(asset));
            image.setPrompt(clean(image.getPrompt(), PROMPT_MAX_LENGTH, "提示词"));
            require(!publishing || !form.isShowPrompt() || !image.getPrompt().isBlank(), "请填写每张图片的发布提示词");
        }
        return ids;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String publish(Long postId, PostDTO form) {
        long user = viewerId();
        users.lockById(user);
        require(postId == null || form.getDraftId() == null, "编辑作品时不能同时发布草稿");
        List<Long> previous = List.of();
        if (postId != null) {
            require(posts.lockOwn(user, postId) != null, "作品不存在或无权编辑");
            previous = posts.excluded(postId);
        } else if (form.getDraftId() != null) {
            previous = lockDraft(form).getExcluded();
        }
        List<Long> ids = validate(form, true, previous);
        if (postId != null) {
            List<Long> originals = posts.pictures(user, postId).stream()
                    .map(item -> id(item.getAssetId())).collect(Collectors.toList());
            require(originals.size() == ids.size() && ids.containsAll(originals), "发布后只能调整图片顺序和封面");
        }
        // 与资产删除共用同一组行锁，避免校验通过后图片被移入回收站。
        require(files.batchOutputs(user, ids, false, true).size() == ids.size(), "含有失效或非本人的图片，请重新选择");
        if (postId == null) {
            PostVO post = new PostVO();
            posts.insert(post, user, form);
            postId = id(post.getId());
        } else {
            posts.update(postId, form);
            posts.clearExcluded(postId);
            events.postChanged(postId);
        }
        posts.picturesUpsert(postId, form.getImages());
        if (!form.getExcluded().isEmpty()) posts.exclude(postId, form.getExcluded());
        if (form.getDraftId() != null) drafts.delete(user, List.of(id(form.getDraftId())));
        return postId.toString();
    }

    @Transactional
    public void delete(long postId) {
        long user = viewerId();
        users.lockById(user);
        require(posts.lockOwn(user, postId) != null, "作品不存在或无权删除");
        posts.delete(postId);
        events.postChanged(postId);
        List<Long> remaining = posts.pins(user);
        if (!remaining.isEmpty()) posts.setPins(user, remaining);
    }

    public List<PostVO> links(long asset) {
        return posts.links(viewerId(), asset);
    }

    // 前端提交完整的新顺序。降档后允许整理或减少超额项，不允许借换位新增置顶。
    @Transactional
    public void reorder(List<String> order) {
        long user = viewerId();
        users.lockById(user);
        List<Long> ids = order.stream().map(value -> id(value)).collect(Collectors.toList());
        require(new HashSet<>(ids).size() == ids.size(), "置顶作品重复");
        int limit = social.pinLimit(user);
        if (ids.size() > limit) {
            require(posts.pins(user).containsAll(ids), "当前最多可置顶 " + limit + " 篇作品");
        }
        posts.clearPins(user);
        if (!ids.isEmpty()) require(posts.setPins(user, ids) == ids.size(), "只能置顶本人已发布的作品");
    }

    private PostDTO read(PostDraftVO row) {
        try {
            PostDTO form = json.readValue(row.getDocument(), PostDTO.class);
            form.setDraftId(row.getId());
            form.setRevision(row.getRevision());
            return form;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("草稿格式异常", e);
        }
    }

    private PostDTO lockDraft(PostDTO form) {
        PostDraftVO draft = drafts.lock(viewerId(), id(form.getDraftId()));
        require(draft != null, "草稿已删除或已发布");
        require(Objects.equals(form.getRevision(), draft.getRevision()), "其他页面已修改草稿，请刷新后重试");
        return read(draft);
    }

    public List<PostDraftVO> drafts() {
        List<PostDraftVO> rows = drafts.list(viewerId());
        rows.forEach(row -> row.setContent(read(row)));
        return rows;
    }

    @Transactional
    public PostDraftVO saveDraft(PostDTO form) {
        long user = viewerId();
        users.lockById(user);
        boolean create = form.getDraftId() == null;
        if (create) require(drafts.count(user) < MAX_DRAFTS, "草稿箱已满，请先整理草稿");
        PostDTO previous = create ? new PostDTO() : lockDraft(form);
        List<Long> added = validate(form, false, previous.getExcluded());
        // 已保存在草稿中的图片可以暂时失效；新选的图片必须来自本人资产。
        previous.getImages().forEach(image -> added.remove(Long.valueOf(image.getAssetId())));
        if (!added.isEmpty()) {
            require(files.batchOutputs(user, added, false, false).size() == added.size(), "只能选择本人的有效资产");
        }
        PostDraftVO row = new PostDraftVO();
        try {
            row.setDocument(json.writeValueAsString(form));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("草稿保存失败", e);
        }
        if (create) drafts.insert(user, row);
        else drafts.update(user, id(form.getDraftId()), row.getDocument());
        return drafts.lock(user, id(create ? row.getId() : form.getDraftId()));
    }

    @Transactional
    public void deleteDrafts(List<String> selected) {
        require(!selected.isEmpty() && selected.size() <= MAX_DRAFTS, "请选择草稿");
        List<Long> ids = selected.stream().map(value -> id(value)).collect(Collectors.toList());
        require(drafts.delete(viewerId(), ids) == ids.size(), "草稿不存在或已被修改");
    }
}
