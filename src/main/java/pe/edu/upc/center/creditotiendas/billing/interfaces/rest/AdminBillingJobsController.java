package pe.edu.upc.center.creditotiendas.billing.interfaces.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.BillingJobsCommandService;
import pe.edu.upc.center.creditotiendas.billing.interfaces.rest.resources.AccountStatementBatchResultResource;
import pe.edu.upc.center.creditotiendas.billing.interfaces.rest.resources.OverdueSweepResultResource;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/**
 * Manual trigger for the two daily Billing jobs ({@code BillingScheduler}), restricted to {@code SYSTEM_ADMIN}.
 * Exists because the jobs only fire automatically at midnight Lima time: without it there is no way to exercise
 * them end-to-end from a test or a demo without waiting for the cron or editing the database by hand.
 */
@RestController
@RequestMapping(value = "/api/v1/admin/billing/jobs", produces = APPLICATION_JSON_VALUE)
@Tag(name = "Admin - Billing Jobs", description = "Manual trigger for the overdue sweep and account statement generation jobs")
@PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class AdminBillingJobsController {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Lima");

    private final BillingJobsCommandService billingJobsCommandService;

    public AdminBillingJobsController(BillingJobsCommandService billingJobsCommandService) {
        this.billingJobsCommandService = billingJobsCommandService;
    }

    @PostMapping("/overdue-sweep")
    @Operation(summary = "Flips PENDING installments due before asOf (default: today) to OVERDUE")
    public ResponseEntity<OverdueSweepResultResource> runOverdueSweep(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        var effectiveDate = asOf != null ? asOf : LocalDate.now(BUSINESS_ZONE);
        var marked = billingJobsCommandService.runOverdueSweep(effectiveDate);
        return ResponseEntity.ok(new OverdueSweepResultResource(effectiveDate, marked));
    }

    @PostMapping("/account-statements")
    @Operation(summary = "Generates the monthly statement of every active profile whose cut-off day matches " +
            "asOf's day of month (default: today), for asOf's period")
    public ResponseEntity<AccountStatementBatchResultResource> runAccountStatementGeneration(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        var effectiveDate = asOf != null ? asOf : LocalDate.now(BUSINESS_ZONE);
        var result = billingJobsCommandService.runAccountStatementGeneration(effectiveDate);
        return ResponseEntity.ok(new AccountStatementBatchResultResource(effectiveDate, result.eligibleProfiles(),
                result.generated(), result.skipped(), result.failed()));
    }
}
