package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.entity.UserInfo;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author G-egg
 * @since 2026-11-26
 */
public interface IUserInfoService extends IService<UserInfo> {
    Result<UserInfo> myInfo(Long userId);
}
