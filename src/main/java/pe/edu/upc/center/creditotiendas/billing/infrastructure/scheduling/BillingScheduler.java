package pe.edu.upc.center.creditotiendas.billing.infrastructure.scheduling;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.BillingJobsCommandService;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Daily jobs that keep Billing in sync with real time:
 * <ul>
 *   <li>Overdue sweep: flips every installment whose due date passed to {@code OVERDUE} and moves the owning
 *       sale to {@code OVERDUE} in Credit.</li>
 *   <li>Account statements: for every active profile whose cut-off day is today, generates its monthly
 *       statement for the current period (US-06). Already-generated statements are skipped.</li>
 * </ul>
 *
 * <p>Both run at 00:05/00:10 Lima time, after midnight, so a payment registered on the due date never ends up
 * as overdue by mistake. The jobs themselves live in {@link BillingJobsCommandService} so the admin endpoints
 * in {@code AdminBillingJobsController} can trigger them manually (tests, demo) with the same logic.</p>
 */
@Slf4j
@Component
public class BillingScheduler {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Lima");

    private final BillingJobsCommandService billingJobsCommandService;

    public BillingScheduler(BillingJobsCommandService billingJobsCommandService) {
        this.billingJobsCommandService = billingJobsCommandService;
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "America/Lima")
    public void sweepOverdueInstallments() {
        billingJobsCommandService.runOverdueSweep(LocalDate.now(BUSINESS_ZONE));
    }

    @Scheduled(cron = "0 10 0 * * *", zone = "America/Lima")
    public void generateDueStatements() {
        billingJobsCommandService.runAccountStatementGeneration(LocalDate.now(BUSINESS_ZONE));
    }
}
