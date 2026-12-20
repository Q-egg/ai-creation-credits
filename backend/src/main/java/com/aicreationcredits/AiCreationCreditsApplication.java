package com.aicreationcredits;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@MapperScan("com.aicreationcredits.mapper")
@SpringBootApplication
public class AiCreationCreditsApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiCreationCreditsApplication.class, args);
    }

}
