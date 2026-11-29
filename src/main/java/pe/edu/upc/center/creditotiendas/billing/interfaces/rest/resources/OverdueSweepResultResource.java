package pe.edu.upc.center.creditotiendas.billing.interfaces.rest.resources;

import java.time.LocalDate;

public record OverdueSweepResultResource(LocalDate asOf, int installmentsMarkedOverdue) {
}
