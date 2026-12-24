package com.aicreationcredits.mapper;

import com.aicreationcredits.dto.FeedQuery;
import com.aicreationcredits.vo.PostVO;
import lombok.Data;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface FeedMapper {
    @Data
    class Candidate {
        private long id;
        private int hotRank;
        private int newRank;
        private int personalRank;
        private int affinity;
        private String category;
        private double heat;
    }

    @Data
    class Interest {
        private long userId;
        private String category;
        private int weight;
    }

    List<Candidate> heat();
    List<Interest> interests();
    List<Candidate> visible(@Param("viewer") long viewer, @Param("query") FeedQuery query);
    List<Candidate> candidates(@Param("viewer") long viewer, @Param("query") FeedQuery query);
    List<PostVO> feed(@Param("viewer") long viewer, @Param("query") FeedQuery query,
                      @Param("ids") List<Long> ids, @Param("pinLimit") int pinLimit, @Param("offset") int offset);
    List<String> recent(@Param("viewer") long viewer);
    List<String> trending(@Param("viewer") long viewer);
    void remember(@Param("viewer") long viewer, @Param("term") String term);
    void forget(@Param("viewer") long viewer, @Param("term") String term);
}
