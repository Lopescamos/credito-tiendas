package pe.edu.upc.center.creditotiendas.billing.application.commandservices;

/**
 * Outcome of running the account statement generation job across every profile whose cut-off day matches
 * {@code asOf}. {@code skipped} counts profiles that already had a statement for the period.
 */
public record AccountStatementBatchResult(int eligibleProfiles, int generated, int skipped, int failed) {
}
