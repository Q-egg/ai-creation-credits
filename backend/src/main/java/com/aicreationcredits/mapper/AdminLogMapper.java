package com.aicreationcredits.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface AdminLogMapper {
    @Insert("INSERT INTO tb_admin_log(actor, action, target, detail, request_id) " +
            "VALUES(#{actor},#{action},#{target},#{detail},#{requestId})")
    void insert(@Param("actor") String actor, @Param("action") String action,
                @Param("target") String target, @Param("detail") String detail, @Param("requestId") String requestId);

    @Select("SELECT CONCAT(target, '/', detail) FROM tb_admin_log WHERE request_id = #{requestId}")
    String adjustment(String requestId);

    @Select("SELECT LAST_INSERT_ID()")
    long lastId();
}
