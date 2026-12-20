package com.aicreationcredits.service;

import com.aicreationcredits.mapper.AdminLogMapper;
import com.aicreationcredits.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminLog {
    private final AdminLogMapper mapper;

    public void record(String action, Object target, String detail) {
        String actor = UserHolder.getUser() == null ? "admin" : "用户 " + UserHolder.getUser().getId();
        mapper.insert(actor, action, String.valueOf(target), detail, null);
    }
}
