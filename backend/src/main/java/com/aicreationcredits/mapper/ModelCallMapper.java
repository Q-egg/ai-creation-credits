package com.aicreationcredits.mapper;

import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

public interface ModelCallMapper {
    void ensureDay(@Param("scope") String scope, @Param("day") LocalDate day);

    int reserve(@Param("scope") String scope, @Param("day") LocalDate day, @Param("limit") int limit);

    void record(@Param("id") String id, @Param("scope") String scope, @Param("day") LocalDate day,
                @Param("userId") long userId, @Param("taskId") Long taskId, @Param("state") String state);

    int begin(String id);

    int confirm(String id);

    int release(@Param("id") String id, @Param("rejected") boolean rejected);
}
