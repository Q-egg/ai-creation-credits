package com.aicreationcredits.service.community;

import com.aicreationcredits.mapper.PostMapper;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.vo.PostVO;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import org.springframework.context.event.EventListener;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class PostService {
    private final PostMapper posts;
    private final UserMapper users;
    private final SocialService social;
    private final InboxEvents events;

    @Transactional
    public PostVO detail(long id, String guest) {
        long viewer = viewerId();
        PostVO post = posts.detail(viewer, id);
        require(post != null, "该作品暂不可见");
        post.setImages(posts.pictures(viewer, id));
        if (post.getAuthorId() == viewer) {
            post.setExcluded(posts.excluded(id));
            post.setPinned(post.getPinOrder() != null && post.getPinOrder() <= social.pinLimit(viewer));
        } else {
            posts.view(id, viewer == 0 ? "g" + guest : "u" + viewer);
        }
        return post;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PostVO react(long id, String kind, boolean active) {
        require(List.of("LIKE", "SAVE", "DISMISS").contains(kind), "未知的作品操作");
        long viewer = viewerId();
        Long author = posts.author(id);
        require(author != null, "作品已删除");
        if (author == viewer) users.lockById(viewer);
        else social.lockPair(author);
        require(posts.detail(viewer, id) != null, "该作品暂不可见");
        if (active) posts.react(viewer, id, kind);
        else posts.undo(viewer, id, kind);
        if (viewer != author && !"DISMISS".equals(kind)) events.changed(author);
        return posts.detail(viewer, id);
    }

    // 结算事务内同步更新。同一任务组的后续补图不再计数。
    @EventListener
    public void onSettlement(ImageTaskProgressVO event) {
        if ("settled".equals(event.getStage()) && !event.getImages().isEmpty()) {
            posts.completeRemix(Long.parseLong(event.getTaskId()));
        }
    }

    @Transactional(readOnly = true)
    public PostVO.Stats stats(long id) {
        PostVO.Stats stats = posts.stats(id, viewerId());
        require(stats != null, "仅作者可以查看作品数据");
        stats.setImages(posts.pictures(viewerId(), id));
        return stats;
    }
}
