package com.aicreationcredits.service;

import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.mapper.ImageReconciliationMapper;
import com.aicreationcredits.mapper.ImageTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.aicreationcredits.constants.CreditConstants.LEDGER_RELEASE;

@Service
@RequiredArgsConstructor
public class ImageReconciliationService {
    private final ImageReconciliationMapper bills;
    private final ImageTaskMapper tasks;
    private final ImageTaskSettlement settlement;

    @Scheduled(initialDelayString = "${ai-creation-credits.image-generation.reconcile-delay-ms:60000}",
            fixedDelayString = "${ai-creation-credits.image-generation.reconcile-interval-ms:3600000}")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reconcile() {
        for (ImageTask task : bills.missingReleases()) {
            tasks.lockAvailablePoints(task.getUserId());
            if (bills.canRelease(task)) settlement.settle(task, LEDGER_RELEASE, task.getCostPoints());
        }
        bills.clearReport();
        bills.rebuildReport();
    }
}
