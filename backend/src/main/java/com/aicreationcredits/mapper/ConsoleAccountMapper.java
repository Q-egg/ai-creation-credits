package com.aicreationcredits.mapper;

import lombok.Data;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface ConsoleAccountMapper {
    @Data
    class Account {
        private long version;
        private String passwordHash;
    }

    @Select("SELECT session_version AS version, password_hash AS passwordHash FROM tb_console_account WHERE account='admin'")
    Account account();

    @Select("SELECT session_version FROM tb_console_account WHERE account='admin'")
    long version();

    @Update("UPDATE tb_console_account SET password_hash=#{hash}, session_version=session_version+1 " +
            "WHERE account='admin' AND session_version=#{version}")
    int change(@Param("hash") String hash, @Param("version") long version);
}
