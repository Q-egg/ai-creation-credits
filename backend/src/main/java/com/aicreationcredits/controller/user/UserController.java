package com.aicreationcredits.controller.user;


import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.LoginFormDTO;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.dto.UserProfileDTO;
import com.aicreationcredits.entity.UserInfo;
import com.aicreationcredits.service.IUserInfoService;
import com.aicreationcredits.service.IUserService;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.UserRewardsVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

/**
 * <p>
 * 前端控制器
 * </p>
 *
 * @author G-egg
 * @since 2026-11-26
 */
@RestController
@RequestMapping("/user")
public class UserController {

    @Resource
    private IUserService userService;

    @Resource
    private IUserInfoService userInfoService;

    @Resource
    private ObjectMapper objectMapper;


    /**
     * 发送手机验证码
     */
    @PostMapping("/code")
    public Result<Void> sendCode(@RequestParam("phone") String phone) {
        // 发送短信验证码并保存验证码
        return userService.sendCode(phone);
    }

    /**
     * 登录功能
     */
    @PostMapping("/login")
    public Result<String> login(@RequestBody LoginFormDTO loginForm){
        // 实现登录功能
        return userService.login(loginForm);
    }

    /**
     * 登出功能
     * @return 无
     */
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader(value = "authorization", required = false) String token){
        return userService.logout(token);
    }

    @PostMapping("/experience")
    public Result<String> experience() {
        return userService.experience();
    }

    @GetMapping("/me")
    public Result<UserDTO> me(){
        // 获取当前登录的用户并返回
        UserDTO user = UserHolder.getUser();
        return Result.ok(user);
    }

    @GetMapping("/info/{id}")
    public Result<UserInfo> info(@PathVariable("id") Long userId){
        return userInfoService.myInfo(userId);
    }

    @GetMapping("/rewards")
    public Result<UserRewardsVO> rewards() {
        return userService.rewards();
    }

    @PostMapping("/sign")
    public Result<Void> sign(){
        return userService.sign();
    }

    @GetMapping("/sign/count")
    public Result<Integer> signCount() {
        return userService.signCount();
    }

    @PostMapping("/password")
    public Result<Void> setPassword(@RequestBody LoginFormDTO loginFormDTO)
    {
        return userService.setPassword(loginFormDTO);
    }

    @PostMapping("/password/reset")
    public Result<Void> resetPassword(@RequestBody LoginFormDTO loginFormDTO)
    {
        return userService.resetPassword(loginFormDTO);
    }

    @PatchMapping("/me")
    public Result<Void> saveMe(@RequestBody JsonNode body) {
        if (!body.isObject() || (body.hasNonNull("gender") && !body.get("gender").isBoolean())
                || (body.hasNonNull("birthday") && !body.get("birthday").isTextual())) {
            return Result.fail("请求参数不合法");
        }
        try {
            return userService.saveMe(objectMapper.treeToValue(body, UserProfileDTO.class));
        } catch (JsonProcessingException e) {
            return Result.fail("请求参数不合法");
        }
    }
}
