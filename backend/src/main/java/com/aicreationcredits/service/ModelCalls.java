package com.aicreationcredits.service;

import com.aicreationcredits.client.QwenImageClient;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.ModelLimits;
import com.aicreationcredits.config.PromptRewriteProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.infra.TrafficGate;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.mapper.ModelCallMapper;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class ModelCalls {
    private static final DefaultRedisScript<Long> QUOTA = new DefaultRedisScript<>();
    static {
        QUOTA.setLocation(new ClassPathResource("model_quota.lua"));
        QUOTA.setResultType(Long.class);
    }

    private final ModelCallMapper calls;
    private final ImageTaskMapper tasks;
    private final TransactionTemplate tx;
    private final StringRedisTemplate redis;
    private final ModelLimits limits;
    private final TrafficProtection traffic;
    private final ImageGenerationProperties images;
    private final PromptRewriteProperties prompts;

    // 与生图任务、冻结流水同一事务。已有请求在进入这里之前已按请求编号返回。
    public boolean admit(ImageTask task) {
        String scope = "image:" + task.getProviderModelName();
        return allowed("admit", scope, task.getUserId(), "")
                && reserve("image:" + task.getId(), scope, task.getUserId(), task.getId(), "RESERVED");
    }

    // 提交标记和未知状态先落库，再发网络请求。返回 false 只表示并发暂满。
    public boolean submit(ImageTask task, Runnable submit) {
        String scope = "image:" + task.getProviderModelName();
        String id = "image:" + task.getId();
        String lease = id + ":" + task.getWorkVersion();
        if (!allowed("enter", scope, task.getUserId(), lease)) return false;
        try {
            boolean started = Boolean.TRUE.equals(tx.execute(status -> {
                if (tasks.markSubmitting(task, images.getTimeoutSeconds()) == 0) return false;
                // 升级前已排队的任务没有预算记录。补预留失败时回滚标记，留给调度重试。
                if (calls.begin(id) == 0 && !reserve(id, scope, task.getUserId(), task.getId(), "UNKNOWN")) {
                    status.setRollbackOnly();
                    return false;
                }
                return true;
            }));
            if (started) submit.run();
            return started;
        } catch (QwenImageClient.SubmissionRejectedException rejected) {
            calls.release(id, true);
            throw rejected;
        } finally {
            leave(scope, lease);
        }
    }

    public void accepted(ImageTask task, String providerId, int interval) {
        tx.executeWithoutResult(status -> {
            calls.confirm("image:" + task.getId());
            tasks.saveProviderTask(task, providerId, interval);
        });
    }

    @EventListener
    public void settled(ImageTaskProgressVO event) {
        // 只释放未发出的调用。提交超时、账单未知的请求不能因用户退款而冲销。
        if ("settled".equals(event.getStage())) calls.release("image:" + event.getTaskId(), false);
    }

    public <T> T text(String stage, long userId, Long taskId, Supplier<T> request) {
        String scope = stage + ":" + prompts.getModel();
        String id = UUID.randomUUID().toString();
        TrafficGate gate = "score".equals(stage) ? traffic.getScore() : traffic.getRewrite();
        TrafficGate.Permit permit = gate.tryEnter();
        if (permit == null) return null;
        boolean entered = false;
        boolean failed = false;
        try {
            entered = allowed("text", scope, userId, id);
            if (!entered || !reserve(id, scope, userId, taskId, "UNKNOWN")) return null;
            T result = request.get();
            failed = result == null;
            if (!failed) calls.confirm(id);
            return result;
        } catch (RuntimeException e) {
            failed = true;
            if (e instanceof HttpClientErrorException && ((HttpClientErrorException) e).getRawStatusCode() != 408) {
                calls.release(id, true);
            }
            throw e;
        } finally {
            if (entered) leave(scope, id);
            permit.finish(failed);
        }
    }

    private boolean reserve(String id, String scope, long userId, Long taskId, String state) {
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        return Boolean.TRUE.equals(tx.execute(status -> {
            calls.ensureDay(scope, day);
            if (calls.reserve(scope, day, limits.limit(scope, "daily", 10000)) == 0) return false;
            calls.record(id, scope, day, userId, taskId, state);
            return true;
        }));
    }

    private boolean allowed(String mode, String scope, long userId, String lease) {
        List<String> keys = List.of("zx:model:user:" + userId, "zx:model:rpm:" + scope,
                "zx:model:global", "zx:model:active:" + scope);
        return Long.valueOf(1).equals(redis.execute(QUOTA, keys, mode,
                String.valueOf(limits.limit("user", "rpm", 120)),
                String.valueOf(limits.limit(scope, "rpm", 600)),
                String.valueOf(limits.limit("global", "rpm", 3000)),
                String.valueOf(limits.limit(scope, "parallel", 8)), lease,
                String.valueOf(Math.max(images.getLeaseSeconds(), prompts.getTimeoutSeconds() + 10))));
    }

    private void leave(String scope, String lease) {
        try {
            redis.opsForZSet().remove("zx:model:active:" + scope, lease);
        } catch (DataAccessException ignored) {
            // Redis 恢复后，过期的并发占位在下次申请时清除。
        }
    }
}
