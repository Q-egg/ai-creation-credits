package com.aicreationcredits.mapper;

import com.aicreationcredits.dto.AdminQuery;
import com.aicreationcredits.entity.ImageFile;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

public interface AdminMapper {
    Map<String,Object> overview();
    List<Map<String,Object>> trend();

    List<Map<String,Object>> users(Page<Map<String,Object>> page, @Param("q") AdminQuery query);
    List<Map<String,Object>> members(Page<Map<String,Object>> page, @Param("q") AdminQuery query);
    List<Map<String,Object>> orders(Page<Map<String,Object>> page, @Param("q") AdminQuery query);
    List<Map<String,Object>> ledger(Page<Map<String,Object>> page, @Param("q") AdminQuery query);
    List<Map<String,Object>> tasks(Page<Map<String,Object>> page, @Param("q") AdminQuery query);
    List<Map<String,Object>> submissions(Page<Map<String,Object>> page, @Param("q") AdminQuery query);
    List<Map<String,Object>> logs(Page<Map<String,Object>> page, @Param("q") AdminQuery query);

    @Update("UPDATE tb_user SET banned=#{banned}, session_version=session_version+1 " +
            "WHERE id=#{userId} AND banned<>#{banned}")
    int ban(@Param("userId") long userId, @Param("banned") boolean banned);

    ImageFile submittedImage(@Param("activityId") long activityId, @Param("userId") long userId,
                             @Param("version") int version);

    int review(@Param("activityId") long activityId, @Param("userId") long userId, @Param("version") int version,
               @Param("status") String status, @Param("note") String note);
}
