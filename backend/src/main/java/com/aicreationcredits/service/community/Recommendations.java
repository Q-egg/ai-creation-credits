package com.aicreationcredits.service.community;

import com.aicreationcredits.dto.FeedQuery;
import com.aicreationcredits.mapper.FeedMapper;
import com.aicreationcredits.mapper.FeedMapper.Candidate;
import com.aicreationcredits.vo.PostVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.ImageTaskConstants.CATEGORIES;

@Slf4j
@Service
@RequiredArgsConstructor
public class Recommendations {
    private static final String HOT = "community:hot";
    private static final String INTERESTS = "community:interests";
    private final FeedMapper feed;
    private final StringRedisTemplate redis;

    // 定时从互动事实重算，撤销、重复事件和时间衰减都无需维护增量计数器。
    @Scheduled(fixedDelay = 30000, initialDelay = 1500)
    public void rebuild() {
        try {
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(HOT + ":building", "1", 25, TimeUnit.SECONDS))) return;
            Set<TypedTuple<String>> heat = new HashSet<>();
            for (Candidate row : feed.heat()) heat.add(new DefaultTypedTuple<>(String.valueOf(row.getId()), row.getHeat()));
            if (heat.isEmpty()) {
                redis.delete(List.of(HOT, INTERESTS));
                return;
            }
            Map<String, String> weights = new HashMap<>();
            weights.put("ready", "1");
            for (FeedMapper.Interest row : feed.interests()) {
                weights.put(row.getUserId() + ":" + row.getCategory(), String.valueOf(row.getWeight()));
            }
            String suffix = ":" + UUID.randomUUID();
            redis.opsForZSet().add(HOT + suffix, heat);
            redis.expire(HOT + suffix, 2, TimeUnit.MINUTES);
            redis.opsForHash().putAll(INTERESTS + suffix, weights);
            redis.expire(INTERESTS + suffix, 2, TimeUnit.MINUTES);
            redis.rename(INTERESTS + suffix, INTERESTS);
            redis.rename(HOT + suffix, HOT);
        } catch (DataAccessException unavailable) {
            log.warn("推荐预计算暂不可用，发现页保留实时排序");
        }
    }

    List<PostVO> page(long viewer, FeedQuery query, int offset) {
        List<Long> ids = snapshot(viewer, query);
        int start = query.getAfter() == null ? offset : ids.indexOf(query.getAfter()) + 1;
        if (start == 0 && offset > 0) start = offset;
        List<PostVO> page = new ArrayList<>();
        while (start < ids.size() && page.size() < query.getSize()) {
            int end = Math.min(ids.size(), start + query.getSize() - page.size());
            // 快照只保存顺序，翻页时仍按当前权限、浏览与屏蔽记录取卡片。
            page.addAll(feed.feed(viewer, query, ids.subList(start, end), 0, 0));
            start = end;
        }
        return page;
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

    private List<Long> snapshot(long viewer, FeedQuery query) {
        String key = "community:page:" + query.getViewerKey() + ":" + query.getCategory() + ":" + query.getSnapshot();
        try {
            if (query.getCurrent() > 1) {
                String cached = redis.opsForValue().get(key);
                if (cached != null) return Arrays.stream(cached.split(",")).map(Long::valueOf).collect(Collectors.toList());
            }
            List<Long> ids = rank(viewer, query);
            if (!ids.isEmpty()) {
                redis.opsForValue().set(key, ids.stream().map(String::valueOf).collect(Collectors.joining(",")), 10, TimeUnit.MINUTES);
            }
            return ids;
        } catch (DataAccessException unavailable) {
            return live(viewer, query);
        }
    }

    private List<Long> live(long viewer, FeedQuery query) {
        List<Candidate> rows = feed.candidates(viewer, query);
        return mix(rows, 0, rows.size());
    }

    private List<Long> rank(long viewer, FeedQuery query) {
        Set<TypedTuple<String>> hot = redis.opsForZSet().reverseRangeWithScores(HOT, 0, -1);
        if (hot == null || hot.isEmpty()) return live(viewer, query);
        Map<Long, Double> scores = new HashMap<>();
        for (TypedTuple<String> value : hot) scores.put(Long.valueOf(value.getValue()), value.getScore());
        List<String> fields = new ArrayList<>(List.of("ready"));
        CATEGORIES.forEach(category -> fields.add(viewer + ":" + category));
        List<String> values = redis.<String, String>opsForHash().multiGet(INTERESTS, fields);
        if (values.isEmpty() || values.get(0) == null) return live(viewer, query);
        List<Candidate> rows = feed.visible(viewer, query);
        int rank = 0;
        for (Candidate row : rows) {
            int field = fields.indexOf(viewer + ":" + row.getCategory());
            String weight = field < 0 ? null : values.get(field);
            row.setAffinity(weight == null ? 0 : Integer.parseInt(weight));
            row.setHeat(scores.getOrDefault(row.getId(), 0d) / (row.getAffinity() < 0 ? 4 : 1));
            row.setNewRank(++rank);
        }
        rows.sort(Comparator.comparingDouble(Candidate::getHeat).reversed()
                .thenComparing(Comparator.comparingLong(Candidate::getId).reversed()));
        for (int i = 0; i < rows.size(); i++) rows.get(i).setHotRank(i + 1);
        rows.sort(Comparator.comparingInt(Candidate::getAffinity).reversed());
        for (int i = 0; i < rows.size(); i++) rows.get(i).setPersonalRank(i + 1);
        return mix(rows, 0, rows.size());
    }
}
