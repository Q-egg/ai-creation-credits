package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import com.aicreationcredits.vo.ImageTaskVO;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.CreditConstants.*;
import static com.aicreationcredits.constants.ImageTaskConstants.*;

@Service
@RequiredArgsConstructor
public class ImageTaskSettlement {
    private final ImageTaskMapper mapper;
    private final ImageGenerationProperties properties;
    private final ImageFileMapper files;
    private final ICreditsClaimService credits;
    private final ApplicationEventPublisher events;

    @Transactional
    public boolean finish(ImageTask task, int status, List<ImageFile> outputs, String failureReason) {
        int count = outputs.size();
        int requested = task.getImageCount();
        if (count > requested || (status == TASK_SUCCEEDED) != (count == requested)
                || (status == TASK_PARTIAL) != (count > 0 && count < requested)) {
            throw new IllegalStateException("成品张数与任务状态不符");
        }
        String first = count == 0 ? null : outputs.get(0).getObjectKey();
        mapper.lockAvailablePoints(task.getUserId());
        if (mapper.finishTask(task.getId(), status, properties.getTimeoutSeconds(), first, failureReason) == 0) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            ImageFile file = outputs.get(i);
            if (!task.getUserId().equals(file.getUserId()) || !task.getId().equals(file.getTaskId())
                    || file.getOutputNo() != i + 1 || (i == 0 && !task.getId().equals(file.getId()))
                    || !ImageTaskStorage.validKey(file) || files.insert(file) != 1) {
                throw new IllegalStateException("成品保存失败，taskId=" + task.getId());
            }
        }

        // 用首次冻结的单价结算，每一步的流水记录该步完成后的账户余额。
        int cost = task.getCostPoints();
        int reference = task.getReferencePoints();
        int unit = (cost - reference) / requested;
        int deducted = count == 0 ? 0 : unit * count + reference;
        settle(task, LEDGER_DEDUCT, deducted);
        settle(task, LEDGER_RELEASE, cost - deducted);
        // 首次产出按用户判断，含部分成功和已被旧版本替换的成品。
        if (count > 0 && !mapper.hasOtherSuccess(task.getUserId(), task.getId())) {
            credits.grantPoints(task.getUserId(), task.getId(), FIRST_IMAGE_POINTS, LEDGER_FIRST_IMAGE);
        }
        events.publishEvent(new ImageTaskProgressVO(task.getUserId(), task.getId().toString(), status,
                "settled", requested, count, outputs.stream().map(ImageTaskVO.Image::new).collect(Collectors.toList())));
        return true;
    }

    private void settle(ImageTask task, int type, int points) {
        if (points == 0) {
            return;
        }
        int availableDelta = type == LEDGER_RELEASE ? points : 0;
        long userId = task.getUserId();
        if (mapper.settlePoints(userId, points, availableDelta) != 1
                || mapper.insertSettlementLedger(userId, task.getId(), type, points, availableDelta) != 1) {
            throw new IllegalStateException("生图点数结算失败，taskId=" + task.getId());
        }
    }
}
