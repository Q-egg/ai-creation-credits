package com.aicreationcredits.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.aicreationcredits.dto.LoginFormDTO;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.vo.UserRewardsVO;
import com.aicreationcredits.dto.UserProfileDTO;
import com.aicreationcredits.entity.User;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author G-egg
 * @since 2026-11-26
 */
public interface IUserService extends IService<User> {


    /**
     * 发送手机验证码
     */
    Result<Void> sendCode(String phone);


    /**
     * 登录功能
     */
    Result<String> login(LoginFormDTO loginForm);

    Result<String> experience();

    Result<String> createAccount(LoginFormDTO loginForm);

    Result<UserRewardsVO> rewards();

    Result<Void> sign();

    Result<Void> logout(String token);

    Result<Integer> signCount();

    Result<Void> setPassword(LoginFormDTO loginFormDTO);

    Result<Void> resetPassword(LoginFormDTO loginFormDTO);

    Result<Void> saveMe(UserProfileDTO userProfileDTO);
}
