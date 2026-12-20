package com.aicreationcredits.service.community;

import com.aicreationcredits.dto.VisibilityDTO;
import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.enums.MembershipPlanEnum;
import com.aicreationcredits.mapper.MembershipPeriodMapper;
import com.aicreationcredits.mapper.SocialMapper;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.vo.ProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class SocialService {
    private static final List<String> LISTS = List.of("FOLLOWING", "FANS", "LIKE", "SAVE");
    private static final List<String> SCOPES = List.of("PUBLIC", "FRIENDS", "SELF", "EXCEPT");
    private final SocialMapper social;
    private final UserMapper users;
    private final MembershipPeriodMapper memberships;
    private final InboxEvents events;

    public int pinLimit(long user) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<MembershipPeriod> periods = memberships.queryPaidPeriods(user, now);
        if (!periods.isEmpty() && periods.get(0).isActive(now)) {
            MembershipPlanEnum plan = MembershipPlanEnum.fromCode(periods.get(0).getPlanCode());
            if (plan != null) return plan.getPinLimit();
        }
        return MembershipPlanEnum.FREE_PIN_LIMIT;
    }

    public ProfileVO profile(long target) {
        long viewer = viewerId();
        ProfileVO person = social.profile(viewer, target);
        require(person != null, "用户不存在或已停用");
        require(!person.isBlockedMe() || person.isBlocked(), "该主页暂不可见");
        if (person.isBlocked()) {
            person.setIntroduce(null);
            person.setCover(null);
            person.setCity(null);
            person.setFans(null);
            person.setFollowee(null);
            person.setPostCount(null);
            person.setReceived(null);
            person.setVisibleLists(List.of());
        } else if (viewer == target) {
            person.setVisibleLists(LISTS);
            person.setPinLimit(pinLimit(target));
        } else {
            person.setVisibleLists(viewer == 0 ? List.of() : social.visibleLists(viewer, target));
        }
        return person;
    }

    public void checkList(long target, String kind) {
        require(viewerId() > 0, "请登录后查看");
        require(profile(target).getVisibleLists().contains(kind), "对方设置了隐私权限");
    }

    public List<ProfileVO> people(long target, String kind, String keyword, int current, int size) {
        require(current > 0 && current <= 1_000_000 && size > 0 && size <= 50, "分页参数无效");
        if ("FOLLOWING".equals(kind) || "FANS".equals(kind)) {
            checkList(target, kind);
        } else if (!"SEARCH".equals(kind)) {
            require(target == viewerId() && target > 0 && List.of("FRIENDS", "UPDATES", "BLOCKS").contains(kind),
                    "无法查看该列表");
        }
        String text = keyword == null ? "" : keyword.strip();
        require(text.length() <= 160 && (!"SEARCH".equals(kind) || !text.isBlank()), "请输入搜索内容");
        return social.people(viewerId(), target, kind, text, (current - 1) * size, size);
    }

    public ProfileVO peer(long target) {
        ProfileVO peer = social.peer(viewerId(), target);
        require(peer != null && viewerId() != target, "对方账号不可用");
        return peer;
    }

    public ProfileVO lockPair(long target) {
        long viewer = viewerId();
        require(viewer > 0 && target != viewer && social.lockPeople(viewer, target).size() == 2, "请选择其他有效用户");
        return social.peer(viewer, target);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProfileVO follow(long target, boolean active) {
        long viewer = viewerId();
        ProfileVO person = lockPair(target);
        require(!person.isBlocked() && !person.isBlockedMe(), "无法关注该用户");
        if (active != person.isFollowing()) {
            if (active) social.follow(viewer, target);
            else social.unfollow(viewer, target);
            events.changed(viewer, target);
        }
        return profile(target);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void block(long target, boolean active) {
        long viewer = viewerId();
        ProfileVO person = lockPair(target);
        if (active == person.isBlocked()) return;
        if (active) {
            social.block(viewer, target);
            social.unfollow(viewer, target);
            social.unfollow(target, viewer);
            social.clearInteractions(viewer, target);
        } else {
            social.unblock(viewer, target);
        }
        events.changed(viewer, target);
    }

    public void seen(long target) {
        social.markSeen(viewerId(), target);
    }

    public Map<String, VisibilityDTO> privacy() {
        Map<String, VisibilityDTO> settings = new LinkedHashMap<>();
        for (String kind : LISTS) {
            VisibilityDTO rule = new VisibilityDTO();
            rule.setVisibility(Objects.requireNonNullElse(social.visibility(viewerId(), kind), "PUBLIC"));
            rule.setExcluded(social.excluded(viewerId(), kind));
            settings.put(kind, rule);
        }
        return settings;
    }

    // 已排除的人取关后仍然有效。只对本次新增的人检查粉丝关系（互关好友也是粉丝）。
    public void validateVisibility(VisibilityDTO rule, List<Long> previous) {
        String scope = rule.getVisibility();
        require(scope != null && SCOPES.contains(scope), "请选择可见范围");
        List<Long> ids = rule.getExcluded();
        require(ids != null && ids.stream().allMatch(x -> x != null && x > 0 && x != viewerId())
                && ids.size() == new HashSet<>(ids).size(), "不可见名单无效");
        if (!"EXCEPT".equals(scope)) {
            rule.setExcluded(List.of());
            return;
        }
        HashSet<Long> added = new HashSet<>(ids);
        added.removeAll(previous);
        if (added.isEmpty()) return;
        List<ProfileVO> people = social.selected(viewerId(), List.copyOf(added));
        require(people.size() == added.size() && people.stream().allMatch(ProfileVO::isFollowsMe),
                "请从粉丝或互关好友中选择");
    }

    public List<ProfileVO> excludedPeople(String kind) {
        require(LISTS.contains(kind), "隐私选项无效");
        List<Long> ids = social.excluded(viewerId(), kind);
        return ids.isEmpty() ? List.of() : social.selected(viewerId(), ids);
    }

    @Transactional
    public void updatePrivacy(String kind, VisibilityDTO rule) {
        require(LISTS.contains(kind), "隐私选项无效");
        long viewer = viewerId();
        users.lockById(viewer);
        validateVisibility(rule, social.excluded(viewer, kind));
        social.saveVisibility(viewer, kind, rule.getVisibility());
        social.clearExcluded(viewer, kind);
        if (!rule.getExcluded().isEmpty()) social.exclude(viewer, kind, rule.getExcluded());
    }
}
