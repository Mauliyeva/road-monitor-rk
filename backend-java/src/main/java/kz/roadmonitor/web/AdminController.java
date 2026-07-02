package kz.roadmonitor.web;

import kz.roadmonitor.goszakup.ContractSyncService;
import kz.roadmonitor.workflow.WarrantyWorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Ручной запуск фоновых задач (обычно выполняются по расписанию, см. SchedulingConfig). */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final ContractSyncService contractSyncService;
    private final WarrantyWorkflowService warrantyWorkflowService;

    @PostMapping("/sync/goszakup")
    public ContractSyncService.SyncResult syncGoszakup(@RequestParam(defaultValue = "12") int months) {
        return contractSyncService.syncAstanaAsphaltContracts(months);
    }

    @PostMapping("/overdue-check")
    public OverdueCheckResult overdueCheck() {
        return new OverdueCheckResult(warrantyWorkflowService.processOverdueTickets());
    }

    public record OverdueCheckResult(int overdueCount) {
    }
}
