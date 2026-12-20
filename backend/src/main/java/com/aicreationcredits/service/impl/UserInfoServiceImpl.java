package com.aicreationcredits.service.impl;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.entity.UserInfo;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.mapper.UserInfoMapper;
import com.aicreationcredits.service.IUserInfoService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author G-egg
 * @since 2026-11-26
 */
@Service
public class UserInfoServiceImpl extends ServiceImpl<UserInfoMapper, UserInfo> implements IUserInfoService {

    @Override
    public Result<UserInfo> myInfo(Long userId) {
        if (!UserHolder.getUser().getId().equals(userId)) {
            return Result.fail("仅可查看本人资料");
        }
        return Result.ok(baseMapper.ownInfo(userId));
    }
}
