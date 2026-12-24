package com.aicreationcredits.mapper;

import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.entity.User;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author G-egg
 * @since 2026-11-26
 */
public interface UserMapper extends BaseMapper<User> {

    @Select("SELECT id FROM tb_user WHERE public_no IS NULL ORDER BY id LIMIT 500")
    List<Long> missingNumbers();

    @Update("UPDATE tb_user SET public_no = #{number} WHERE id = #{id} AND public_no IS NULL")
    void assignNumber(@Param("id") long id, @Param("number") int number);

    @Update("UPDATE tb_post SET search_version=search_version+1 WHERE author_id=#{userId} AND deleted=0")
    void refreshAuthorPosts(@Param("userId") long userId);

    @Select("SELECT id FROM tb_user WHERE id = #{userId} FOR UPDATE")
    Long lockById(@Param("userId") Long userId);

    @Select("SELECT id, public_no AS publicNo, nick_name AS nickName, icon, CONCAT(LEFT(phone,3), ' **** ', RIGHT(phone,4)) AS maskedPhone, "
            + "COALESCE(password != '', 0) AS hasPassword FROM tb_user "
            + "WHERE id = #{userId} AND banned = 0 AND session_version = #{version}")
    UserDTO sessionUser(@Param("userId") long userId, @Param("version") long version);

}
