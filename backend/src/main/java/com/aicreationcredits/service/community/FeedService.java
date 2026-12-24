package com.aicreationcredits.service.community;

import com.aicreationcredits.dto.FeedQuery;
import com.aicreationcredits.mapper.FeedMapper;
import com.aicreationcredits.vo.PostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

import static com.aicreationcredits.constants.ImageTaskConstants.CATEGORIES;
import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class FeedService {
    private final FeedMapper feed;
    private final SocialService social;
    private final Recommendations recommendations;
    private final PostSearchIndex search;

    public List<PostVO> list(FeedQuery query, String visitor) {
        String tab = query.getTab();
        int size = query.getSize();
        require(query.getCurrent() > 0 && query.getCurrent() <= 1_000_000 && size > 0 && size <= 50, "分页参数无效");
        require(query.getCategory() == null || query.getCategory().isEmpty()
                || CATEGORIES.contains(query.getCategory()), "分类不存在");
        String keyword = query.getKeyword() == null ? "" : query.getKeyword().strip();
        require(keyword.codePointCount(0, keyword.length()) <= 80, "搜索词过长");
        query.setKeyword(keyword);
        int offset = (query.getCurrent() - 1) * size;
        int limit = 0;
        long viewer = viewerId();
        if ("DISCOVER".equals(tab)) {
            if (keyword.isEmpty()) {
                require(query.getSnapshot() == null || query.getSnapshot().matches("[a-zA-Z0-9_-]{1,64}"), "推荐快照无效");
                query.setViewerKey(viewer > 0 ? "u" + viewer : visitor.matches("[a-f0-9]{32}") ? "g" + visitor : null);
                return recommendations.page(viewer, query, offset);
            }
            return feed.feed(viewer, query, search.find(query.getTerms()), 0, offset);
        } else if ("FOLLOWING".equals(tab)) {
            require(viewer > 0, "请先登录");
        } else {
            Long owner = query.getAuthorId();
            require(owner != null && owner > 0, "请选择用户");
            if ("PROFILE".equals(tab) || "PINS".equals(tab)) {
                require(!"PINS".equals(tab) || owner == viewer, "只能管理自己的置顶");
                limit = social.pinLimit(owner);
            } else {
                require("LIKE".equals(tab) || "SAVE".equals(tab), "作品列表不存在");
                social.checkList(owner, tab);
            }
        }
        return feed.feed(viewer, query, null, limit, offset);
    }

    public Map<String, List<String>> suggestions() {
        long viewer = viewerId();
        return Map.of("recent", viewer == 0 ? List.of() : feed.recent(viewer), "trending", feed.trending(viewer));
    }

    public void remember(String keyword) {
        String term = keyword.strip();
        require(!term.isEmpty() && term.codePointCount(0, term.length()) <= 80, "请输入 1～80 字搜索内容");
        feed.remember(viewerId(), term);
    }

    public void forget(String keyword) {
        feed.forget(viewerId(), keyword);
    }
}
