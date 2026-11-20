package pe.edu.upc.center.creditotiendas.billing.application.commandservices;

import java.time.LocalDate;

/**
 * The two daily jobs of Billing, extracted so both {@code BillingScheduler} (automatic, at midnight) and the
 * admin endpoints (manual trigger, for tests and the demo) run the exact same logic.
 */
public interface BillingJobsCommandService {

    /**
     * @return the number of installments flipped to {@code OVERDUE}
     */
    int runOverdueSweep(LocalDate asOf);

    /**
     * Generates the monthly statement of every active profile whose cut-off day equals {@code asOf}'s day of
     * month, for the period containing {@code asOf}.
     */
    AccountStatementBatchResult runAccountStatementGeneration(LocalDate asOf);
}
