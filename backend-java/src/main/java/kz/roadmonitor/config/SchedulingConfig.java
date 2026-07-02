package kz.roadmonitor.config;

import kz.roadmonitor.goszakup.ContractSyncService;
import kz.roadmonitor.workflow.WarrantyWorkflowService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Периодические задачи: ежедневная синхронизация договоров, ежечасная проверка просрочек. */
@Slf4j
@Component
@EnableScheduling
@RequiredArgsConstructor
public class SchedulingConfig {

    private final ContractSyncService contractSyncService;
    private final WarrantyWorkflowService warrantyWorkflowService;

    @Scheduled(cron = "0 0 3 * * *") // раз в сутки в 03:00
    public void dailyGoszakupSync() {
        log.info("плановая синхронизация goszakup...");
        contractSyncService.syncAstanaAsphaltContracts(12);
    }

    @Scheduled(cron = "0 0 * * * *") // раз в час
    public void hourlyOverdueCheck() {
        warrantyWorkflowService.processOverdueTickets();
    }
}
