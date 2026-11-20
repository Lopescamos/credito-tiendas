package pe.edu.upc.center.creditotiendas.billing.interfaces.rest.resources;

import java.time.LocalDate;

public record AccountStatementBatchResultResource(
        LocalDate asOf,
        int eligibleProfiles,
        int generated,
        int skipped,
        int failed) {
}
