package com.aicreationcredits.mapper;

import com.aicreationcredits.vo.ProfileVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface SocialMapper {
    List<Long> lockPeople(@Param("me") long me, @Param("other") long other);

    ProfileVO peer(@Param("viewer") long viewer, @Param("target") long target);
    ProfileVO profile(@Param("viewer") long viewer, @Param("target") long target);
    List<ProfileVO> people(@Param("viewer") long viewer, @Param("target") long target,
                           @Param("kind") String kind, @Param("keyword") String keyword,
                           @Param("offset") int offset, @Param("size") int size);
    List<ProfileVO> selected(@Param("viewer") long viewer, @Param("ids") List<Long> ids);
    int follow(@Param("viewer") long viewer, @Param("target") long target);
    int unfollow(@Param("viewer") long viewer, @Param("target") long target);
    void markSeen(@Param("viewer") long viewer, @Param("target") long target);
    void block(@Param("viewer") long viewer, @Param("target") long target);
    void unblock(@Param("viewer") long viewer, @Param("target") long target);
    void clearInteractions(@Param("viewer") long viewer, @Param("target") long target);

    String visibility(@Param("target") long target, @Param("kind") String kind);
    List<Long> excluded(@Param("target") long target, @Param("kind") String kind);
    List<String> visibleLists(@Param("viewer") long viewer, @Param("target") long target);
    void saveVisibility(@Param("viewer") long viewer, @Param("kind") String kind, @Param("visibility") String visibility);
    void clearExcluded(@Param("viewer") long viewer, @Param("kind") String kind);
    void exclude(@Param("viewer") long viewer, @Param("kind") String kind, @Param("ids") List<Long> ids);
}
