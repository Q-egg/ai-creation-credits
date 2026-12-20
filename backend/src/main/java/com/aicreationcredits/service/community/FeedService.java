package com.aicreationcredits.service.community;

import com.aicreationcredits.dto.FeedQuery;
import com.aicreationcredits.mapper.FeedMapper;
import com.aicreationcredits.mapper.FeedMapper.Candidate;
import com.aicreationcredits.vo.PostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.ImageTaskConstants.CATEGORIES;
import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class FeedService {
    private final FeedMapper feed;
    private final SocialService social;

    public List<PostVO> list(FeedQuery query) {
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
                List<Candidate> rows = feed.candidates(viewer, query, offset + size);
                List<Long> ids = mix(rows, offset, size);
                return ids.isEmpty() ? List.of() : feed.feed(viewer, query, ids, 0, 0);
            }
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

    // 每十篇按 5:3:2 交错取出。热门/最新负责补齐没有兴趣信号的首访和不足的候选。
    static List<Long> mix(List<Candidate> candidates, int offset, int size) {
        Queue<Candidate> personal = candidates.stream().filter(row -> row.getAffinity() > 0)
                .sorted(Comparator.comparingInt(Candidate::getPersonalRank)).collect(Collectors.toCollection(ArrayDeque::new));
        Queue<Candidate> hot = candidates.stream().sorted(Comparator.comparingInt(Candidate::getHotRank))
                .collect(Collectors.toCollection(ArrayDeque::new));
        Queue<Candidate> recent = candidates.stream().sorted(Comparator.comparingInt(Candidate::getNewRank))
                .collect(Collectors.toCollection(ArrayDeque::new));
        List<Queue<Candidate>> slots = List.of(personal, hot, recent, personal, hot, personal, recent, personal, hot, personal);
        Set<Long> selected = new LinkedHashSet<>();
        while (selected.size() < offset + size) {
            Queue<Candidate> slot = slots.get(selected.size() % slots.size());
            if (!pick(slot, selected) && !pick(hot, selected) && !pick(recent, selected)) break;
        }
        return selected.stream().skip(offset).collect(Collectors.toList());
    }

    private static boolean pick(Queue<Candidate> queue, Set<Long> selected) {
        while (!queue.isEmpty()) {
            if (selected.add(queue.remove().getId())) return true;
        }
        return false;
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
