package com.aicreationcredits.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.dto.ImageTaskDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.entity.ImageTaskReference;
import com.aicreationcredits.entity.ImageTransfer;
import com.aicreationcredits.mapper.ImageTransferMapper;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.infra.Transactions;
import com.aicreationcredits.mq.ImageTaskSchedule;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.PostMapper;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.service.IImageTaskService;
import com.aicreationcredits.service.IProjectsService;
import com.aicreationcredits.service.ImagePricingService;
import com.aicreationcredits.service.ImageTaskSettlement;
import com.aicreationcredits.service.ModelCalls;
import com.aicreationcredits.utils.IdUtils;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageEstimateVO;
import com.aicreationcredits.vo.ImageTaskVO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.aicreationcredits.constants.CreditConstants.LEDGER_FREEZE;
import static com.aicreationcredits.constants.ImageTaskConstants.*;
import static com.aicreationcredits.constants.RedisConstants.IMAGE_TASK_ID_PREFIX;
import static com.aicreationcredits.constants.SystemConstants.INVALID_PAGE;
import static com.aicreationcredits.constants.SystemConstants.PAGE_SIZE_LIMIT;
import static com.aicreationcredits.utils.IdUtils.*;
import static java.util.stream.Collectors.*;

@Service
public class ImageTaskServiceImpl extends ServiceImpl<ImageTaskMapper, ImageTask> implements IImageTaskService {

    @Resource
    private ImageGenerationProperties imageGenerationProperties;

    @Resource
    private TrafficProtection traffic;

    @Resource
    private ImagePricingService pricing;

    @Resource
    private ImageTaskSettlement settlement;

    @Resource
    private ImageFileMapper files;

    @Resource
    private ImageTransferMapper transfers;

    @Resource
    private PostMapper posts;

    @Resource
    private RedisIdWorker redisIdWorker;

    @Resource
    private IProjectsService projectsService;

    @Resource
    private ImageTaskSchedule schedule;

    @Resource
    private ModelCalls modelCalls;

    @Override
    public Result<ImageEstimateVO> estimate(ImageTaskDTO dto) {
        if (dto.getProjectId() != null || dto.getRequestId() != null || dto.getEstimateId() != null) {
            return Result.fail("询价只需提供生成参数或来源任务");
        }
        String action = Objects.requireNonNullElse(dto.getAction(), "CREATE");
        ImageTask task = new ImageTask();
        task.setUserId(UserHolder.getUser().getId());
        String error = prepare(task, dto, action, dto.getSourceTaskId());
        return error == null ? pricing.quote(task, true) : Result.fail(error);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<ImageTaskVO> submitImageTask(ImageTaskDTO dto, String action, String sourceTaskId) {
        if (!isValidRequestId(dto.getRequestId())) {
            return Result.fail("请求 ID 须为 1–64 个 ASCII 字符");
        }
        if (dto.getSourceTaskId() != null || dto.getAction() != null
                || sourceTaskId != null && dto.hasGenerationOptions()) {
            return Result.fail("提交参数与操作不匹配");
        }

        long userId = UserHolder.getUser().getId();
        Long available = getBaseMapper().lockAvailablePoints(userId);
        // 先匹配原始请求字节。重发已受理请求不依赖报价有效期、会员或消息当前状态。
        List<ImageTask> matches = getBaseMapper().selectList(new QueryWrapper<ImageTask>().eq("user_id", userId)
                .apply("CAST(request_id AS BINARY) = CAST({0} AS BINARY)", dto.getRequestId()).last("LIMIT 2"));
        if (matches.size() > 1) return Result.fail("历史请求编号冲突，请联系管理员核对");
        if (!matches.isEmpty()) {
            ImageTask existing = matches.get(0);
            return sameRequest(existing, dto, action, sourceTaskId)
                    ? Result.ok(new ImageTaskVO(existing)) : Result.fail("请求 ID 已用于其他生图参数");
        }

        if (traffic.getProvider().isOpen() || traffic.getQueries().isOpen()) {
            return Result.fail("生图服务暂不可用，请稍后重试");
        }
        ImageTask task = new ImageTask();
        task.setUserId(userId);
        task.setRequestId(dto.getRequestId());
        task.setEstimateId(dto.getEstimateId());
        String error = prepare(task, dto, action, sourceTaskId);
        if (error != null) {
            return Result.fail(error);
        }
        if (getBaseMapper().lockActiveProject(userId, task.getProjectId()) == null) {
            return Result.fail("项目不存在或已移入回收站");
        }
        Result<ImageEstimateVO> quote = pricing.quote(task, false);
        if (!quote.getSuccess()) {
            return Result.fail(quote.getErrorMsg());
        }
        ImageGenerationProperties.Model model = imageGenerationProperties.resolveModel(task.getModelCode());
        if (model == null || StrUtil.isBlank(model.getModelName())) {
            return Result.fail("生图模型无效");
        }
        if (!imageGenerationProperties.isProviderConfigured() || !imageGenerationProperties.getOss().isConfigured()) {
            return Result.fail("生图服务暂不可用");
        }
        if (getBaseMapper().hasPendingTask(userId)) {
            return Result.fail("已有生图任务正在排队或生成，请等待任务结束后再提交");
        }
        int cost = quote.getData().getCostPoints();
        if (available == null || available < cost) {
            return Result.fail("可用点数不足");
        }

        if (getBaseMapper().backlogFull(imageGenerationProperties.getMaxPendingTasks())) {
            return Result.fail("生图任务积压，请稍后再试");
        }
        long taskId = redisIdWorker.nextId(IMAGE_TASK_ID_PREFIX);
        task.setId(taskId);
        task.setCostPoints(cost);
        task.setComplexityLevel(quote.getData().getComplexityLevel());
        task.setStatus(TASK_QUEUED);
        task.setProviderModelName(model.getModelName());

        if (!modelCalls.admit(task)) return Result.fail("模型调用额度不足，请稍后重试");
        if (getBaseMapper().freezePoints(userId, cost) != 1 || !save(task)
                || getBaseMapper().insertFreezeLedger(userId, taskId, cost, LEDGER_FREEZE) != 1) {
            throw new IllegalStateException("生图任务提交失败，taskId=" + taskId);
        }
        if (task.getRemixImageId() != null) {
            posts.startRemix(taskId, task.getRemixImageId(), userId);
        }
        List<Long> ids = task.getReferenceFileIds();
        if (!ids.isEmpty()) {
            if (files.insertReferences(taskId, ids) != ids.size()) {
                throw new IllegalStateException("保存参考图顺序失败");
            }
            files.retainUploads(userId, ids);
        }
        Transactions.afterCommit(() -> schedule.index(taskId, 0));
        return Result.ok(new ImageTaskVO(task));
    }

    private boolean sameRequest(ImageTask existing, ImageTaskDTO dto, String action, String sourceTaskId) {
        if (!Objects.equals(existing.getEstimateId(), dto.getEstimateId())) {
            return false;
        }
        if (sourceTaskId != null) {
            return existing.getRetrySourceTaskId() != null
                    && existing.getRetrySourceTaskId().equals(parsePositiveId(sourceTaskId))
                    && "RETRY".equals(action) == (existing.getRootTaskId() != null);
        }
        ImageTask task = new ImageTask();
        task.setUserId(existing.getUserId());
        task.setRequestId(dto.getRequestId());
        return existing.getRetrySourceTaskId() == null && readOptions(task, dto) == null
                && Objects.requireNonNullElse(existing.getRequestProjectId(), existing.getProjectId()).equals(task.getProjectId())
                && existing.getPrompt().equals(task.getPrompt())
                && existing.getModelCode().equals(task.getModelCode())
                && existing.getQuality().equals(task.getQuality())
                && existing.getAspectRatio().equals(task.getAspectRatio())
                && existing.getImageCount().equals(task.getImageCount())
                && referenceIds(existing.getId()).equals(task.getReferenceFileIds())
                && Objects.equals(posts.remixImage(existing.getId()), task.getRemixImageId());
    }

    private String prepare(ImageTask task, ImageTaskDTO dto, String action, String sourceTaskId) {
        String error;
        if ("CREATE".equals(action) && sourceTaskId == null) {
            error = readOptions(task, dto);
            if (error == null && task.getRemixImageId() != null
                    && posts.remixAuthor(task.getUserId(), task.getRemixImageId()) == null) {
                return "该作品暂不支持生成同款";
            }
        } else if (("RETRY".equals(action) || "REGENERATE".equals(action)) && !dto.hasGenerationOptions()) {
            error = readSource(task, sourceTaskId, "RETRY".equals(action));
        } else {
            return "生图操作或参数无效";
        }
        if (error != null) {
            return error;
        }
        List<Long> ids = task.getReferenceFileIds();
        if (!ids.isEmpty()) {
            List<ImageFile> available = files.findAvailable(task.getUserId(), ids, task.getRequestId() != null);
            if (available.size() != ids.stream().distinct().count()
                    || !available.stream().allMatch(ImageTaskStorage::validKey)) {
                return "参考图不存在或已失效，请重新上传";
            }
        }
        return null;
    }

    private String readOptions(ImageTask task, ImageTaskDTO dto) {
        String prompt = StrUtil.trim(dto.getPrompt());
        if (StrUtil.isBlank(prompt) || prompt.codePointCount(0, prompt.length()) > PROMPT_MAX_LENGTH) {
            return "提示词须为 1–500 字";
        }
        if (dto.getRemixImageId() != null) {
            task.setRemixImageId(parsePositiveId(dto.getRemixImageId()));
            if (task.getRemixImageId() == null) return "同款图片编号无效";
        }
        task.setPrompt(prompt);
        task.setModelCode(dto.getModelCode());
        task.setQuality(Objects.requireNonNullElse(dto.getQuality(), "1K"));
        task.setAspectRatio(Objects.requireNonNullElse(dto.getAspectRatio(), "1:1"));
        task.setImageCount(Objects.requireNonNullElse(dto.getImageCount(), 1));
        if (!SIZES.containsKey(task.getAspectRatio()) || !List.of("1K", "2K").contains(task.getQuality())
                || task.getImageCount() < 1 || task.getImageCount() > 4) {
            return "图片比例、画质或张数无效";
        }
        if (dto.getReferenceFileIds() != null) {
            List<Long> ids = dto.getReferenceFileIds().stream().map(IdUtils::parsePositiveId).collect(toList());
            if (ids.size() > 3 || ids.contains(null)) {
                return "请提供最多 3 张有效参考图";
            }
            task.setReferenceFileIds(ids);
            task.setReferencePoints(ids.size() * 5);
        }
        if (task.getRequestId() != null) {
            Long projectId = parsePositiveId(dto.getProjectId());
            if (dto.getProjectId() == null) {
                projectId = projectsService.getOrCreateDefaultProjectId(task.getUserId());
            } else if (projectId == null) {
                return "项目不存在";
            }
            task.setProjectId(projectId);
        }
        return null;
    }

    private String readSource(ImageTask task, String sourceTaskId, boolean retry) {
        Long id = parsePositiveId(sourceTaskId);
        if (id == null) {
            return "生图任务 ID 无效";
        }
        long userId = task.getUserId();
        ImageTask source = getBaseMapper().selectOne(new QueryWrapper<ImageTask>()
                .eq("id", id).eq("user_id", userId).eq("deleted", false));
        if (source == null) {
            return "生图任务不存在";
        }
        if (source.getFinishTime() == null) {
            return "当前任务尚未结束";
        }

        List<ImageTask> attempts = getBaseMapper().queryAttempts(userId, null, List.of(source.messageId()));
        ImageTask original = attempts.get(0);
        int saved = 0;
        if (retry) {
            if (!id.equals(attempts.get(attempts.size() - 1).getId())) {
                return "消息已更新，请刷新后重试";
            }
            saved = files.findOutputs(userId, outputTaskIds(attempts)).size();
            if (saved >= original.getImageCount()) {
                return "该消息已全部生成，无需补图";
            }
            task.setRootTaskId(original.getId());
        }
        task.setRetrySourceTaskId(id);
        task.setProjectId(original.getProjectId());
        task.setPrompt(original.getPrompt());
        task.setModelCode(ImageGenerationProperties.currentCode(original.getModelCode()));
        task.setAspectRatio(original.getAspectRatio());
        task.setQuality(original.getQuality());
        task.setImageCount(original.getImageCount() - saved);
        List<Long> ids = referenceIds(original.getId());
        task.setReferenceFileIds(ids);
        task.setReferencePoints(saved > 0 ? 0 : ids.size() * 5);
        return null;
    }

    private List<Long> referenceIds(long taskId) {
        return getBaseMapper().queryReferences(List.of(taskId)).stream()
                .map(ImageTaskReference::getFileId).collect(toList());
    }

    private List<Long> outputTaskIds(List<ImageTask> attempts) {
        return attempts.stream().filter(task -> !task.isDeleted()).map(ImageTask::getId).collect(toList());
    }

    @Override
    public Result<Void> cancelQueuedTask(String taskId) {
        Long id = parsePositiveId(taskId);
        if (id == null) return Result.fail("生图任务 ID 无效");
        long userId = UserHolder.getUser().getId();
        ImageTask task = getBaseMapper().selectOne(new QueryWrapper<ImageTask>()
                .eq("id", id).eq("user_id", userId).eq("deleted", false));
        if (task == null) return Result.fail("生图任务不存在");
        if (task.getStatus() == TASK_CANCELLED) return Result.ok();
        // 和消费者竞争同一条排队记录。只有成功从排队转为已停止，才在结算事务内退回冻结点数。
        if (task.getStatus() == TASK_QUEUED) {
            if (settlement.finish(task, TASK_CANCELLED, List.of(), null)) return Result.ok();
            ImageTask latest = getBaseMapper().selectById(id);
            if (latest != null && latest.getStatus() == TASK_CANCELLED) return Result.ok();
        }
        return Result.fail("任务已开始或已结束，无法停止，可在历史记录查看结果");
    }

    @Override
    @Transactional(readOnly = true)
    public Result<ImageTaskVO.Detail> queryImageTask(String taskId) {
        Long id = parsePositiveId(taskId);
        if (id == null) {
            return Result.fail("生图任务 ID 无效");
        }
        return detail(UserHolder.getUser().getId(), id);
    }

    @Override
    @Transactional(readOnly = true)
    public Result<ImageTaskVO.Detail> detail(long userId, long id) {
        List<ImageTask> tasks = getBaseMapper().queryAttempts(userId, id, null);
        if (tasks.isEmpty()) {
            return Result.fail("生图任务不存在");
        }
        ImageTask task = tasks.get(0);
        task.setReferenceFileIds(referenceIds(id));
        List<ImageTaskVO.Image> images = files.findOutputs(userId, List.of(id)).stream()
                .map(ImageTaskVO.Image::new).collect(toList());
        int received = task.getStatus() == TASK_SETTLING
                ? (int) transfers.list(id).stream().filter(p -> p.getStatus() == ImageTransfer.SAVED).count() : 0;
        return Result.ok(new ImageTaskVO.Detail(task, images, received));
    }

    @Override
    @Transactional(readOnly = true)
    public Result<List<ImageTaskVO.Message>> queryImageHistory(String projectId, String sort, int current, int size) {
        Long id = parsePositiveId(projectId);
        if (projectId != null && id == null) {
            return Result.fail("项目 ID 无效");
        }
        if (current < 1 || size < 1 || size > PAGE_SIZE_LIMIT) {
            return Result.fail(INVALID_PAGE);
        }
        if (!"asc".equals(sort) && !"desc".equals(sort)) {
            return Result.fail("排序方式错误");
        }
        Page<Long> page = new Page<>(current, size);
        long userId = UserHolder.getUser().getId();
        List<Long> roots = getBaseMapper().queryMessages(page, userId, id, sort);
        long imageTotal = page.getTotal() == 0 ? 0 : getBaseMapper().countHistoryImages(userId, id);
        if (roots.isEmpty()) {
            return new ImageTaskVO.History(List.of(), page.getTotal(), imageTotal);
        }

        // 先按消息分页，再批量读取本页的尝试、成品和原始参考图，避免补图截断分页。
        List<ImageTask> tasks = getBaseMapper().queryAttempts(userId, null, roots);
        Map<Long, List<ImageTask>> attempts = tasks.stream().collect(groupingBy(ImageTask::messageId));
        Map<Long, List<ImageTaskVO.Image>> images = files.findOutputs(userId, outputTaskIds(tasks)).stream()
                .collect(groupingBy(ImageFile::getTaskId, mapping(ImageTaskVO.Image::new, toList())));
        Map<Long, List<Long>> references = getBaseMapper().queryReferences(roots).stream()
                .collect(groupingBy(ImageTaskReference::getTaskId, mapping(ImageTaskReference::getFileId, toList())));
        List<ImageTaskVO.Message> messages = roots.stream().map(root -> {
            List<ImageTask> group = attempts.get(root);
            group.get(0).setReferenceFileIds(references.getOrDefault(root, List.of()));
            return new ImageTaskVO.Message(group, group.stream()
                    .flatMap(task -> images.getOrDefault(task.getId(), List.of()).stream()).collect(toList()));
        }).collect(toList());
        return new ImageTaskVO.History(messages, page.getTotal(), imageTotal);
    }
}
