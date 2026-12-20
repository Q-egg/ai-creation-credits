package com.aicreationcredits.controller.admin;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.service.ConsoleSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/auth/console")
@RequiredArgsConstructor
public class ConsoleSessionController {
    private final ConsoleSessionService sessions;

    @PostMapping("/tickets")
    public Result<String> login(@RequestBody Map<String, String> body) {
        return sessions.login(body.get("account"), body.get("password"));
    }

    @PostMapping("/session")
    public Result<String> redeem(@RequestBody Map<String, String> body) {
        return sessions.redeem(body.get("ticket"));
    }

    @PutMapping("/password")
    public Result<Void> changePassword(@RequestBody Map<String, String> body) {
        return sessions.changePassword(body.get("oldPassword"), body.get("password"));
    }

    @DeleteMapping("/session")
    public Result<Void> logout(@RequestHeader("authorization") String token) {
        return sessions.logout(token);
    }
}
