package com.aicreationcredits.service;

import com.aicreationcredits.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Component
@RequiredArgsConstructor
public class PublicNumbers implements ApplicationRunner {
    private final UserMapper users;

    // 与新用户注册共用同一条带唯一约束的更新，多实例同时补号也不会改动已有号码。
    @Override
    public void run(ApplicationArguments args) {
        List<Long> batch;
        while (!(batch = users.missingNumbers()).isEmpty()) {
            batch.forEach(id -> assign(users, id));
        }
    }

    public static void assign(UserMapper users, long userId) {
        for (int attempt = 0; attempt < 16; attempt++) {
            try {
                users.assignNumber(userId, ThreadLocalRandom.current().nextInt(100_000_000, 1_000_000_000));
                return;
            } catch (DuplicateKeyException collision) {
                if (attempt == 15) throw collision;
            }
        }
    }
}
