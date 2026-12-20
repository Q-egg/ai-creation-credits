package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.UserInfo;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Select;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author G-egg
 * @since 2026-11-26
 */
public interface UserInfoMapper extends BaseMapper<UserInfo> {

    @Select("SELECT u.id AS user_id, i.city, i.cover, i.introduce, i.gender, i.birthday, i.credits, i.level, "
            + "(SELECT COUNT(*) FROM tb_follow WHERE author_id = u.id) AS fans, "
            + "(SELECT COUNT(*) FROM tb_follow WHERE user_id = u.id) AS followee "
            + "FROM tb_user u LEFT JOIN tb_user_info i ON i.user_id = u.id WHERE u.id = #{userId}")
    UserInfo ownInfo(Long userId);
}
