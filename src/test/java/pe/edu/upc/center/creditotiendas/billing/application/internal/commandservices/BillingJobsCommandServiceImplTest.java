package pe.edu.upc.center.creditotiendas.billing.application.internal.commandservices;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.AccountStatementCommandService;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.InstallmentCommandService;
import pe.edu.upc.center.creditotiendas.billing.application.internal.outboundservices.acl.ExternalCreditService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.AccountStatement;
import pe.edu.upc.center.creditotiendas.billing.domain.model.commands.GenerateAccountStatementCommand;
import pe.edu.upc.center.creditotiendas.billing.domain.model.commands.MarkOverdueInstallmentsCommand;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the two manually-triggerable Billing jobs: the overdue sweep and the account statement
 * batch generation, both also fired automatically by {@code BillingScheduler}.
 */
@ExtendWith(MockitoExtension.class)
class BillingJobsCommandServiceImplTest {

    @Mock private InstallmentCommandService installmentCommandService;
    @Mock private AccountStatementCommandService accountStatementCommandService;
    @Mock private ExternalCreditService externalCreditService;

    private BillingJobsCommandServiceImpl service;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        service = new BillingJobsCommandServiceImpl(
                installmentCommandService, accountStatementCommandService, externalCreditService);
    }

    @Test
    void overdueSweepDelegatesToInstallmentCommandServiceAndReturnsItsCount() {
        var asOf = LocalDate.parse("2026-02-01");
        when(installmentCommandService.handle(new MarkOverdueInstallmentsCommand(asOf))).thenReturn(3);

        var result = service.runOverdueSweep(asOf);

        assertThat(result).isEqualTo(3);
    }

    @Test
    void overdueSweepReturnsZeroWhenTheUnderlyingCommandThrows() {
        var asOf = LocalDate.parse("2026-02-01");
        when(installmentCommandService.handle(any(MarkOverdueInstallmentsCommand.class)))
                .thenThrow(new RuntimeException("db down"));

        var result = service.runOverdueSweep(asOf);

        assertThat(result).isZero();
    }

    @Test
    void accountStatementGenerationCountsSuccessesSkipsAndFailures() {
        var asOf = LocalDate.parse("2026-02-15");
        var period = YearMonth.from(asOf);
        when(externalCreditService.fetchActiveProfileIdsByCutoffDay(15)).thenReturn(List.of(1L, 2L, 3L, 4L));
        given(accountStatementCommandService.handle(new GenerateAccountStatementCommand(1L, period)))
                .willReturn(Result.success(mock(AccountStatement.class)));
        given(accountStatementCommandService.handle(new GenerateAccountStatementCommand(2L, period)))
                .willReturn(Result.failure(ApplicationError.conflict("AccountStatement", "already exists")));
        given(accountStatementCommandService.handle(new GenerateAccountStatementCommand(3L, period)))
                .willReturn(Result.failure(ApplicationError.notFound("CreditProfile", "3")));
        given(accountStatementCommandService.handle(new GenerateAccountStatementCommand(4L, period)))
                .willThrow(new RuntimeException("db down"));

        var result = service.runAccountStatementGeneration(asOf);

        assertThat(result.eligibleProfiles()).isEqualTo(4);
        assertThat(result.generated()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.failed()).isEqualTo(2);
    }

    @Test
    void accountStatementGenerationIsEmptyWhenNoProfileHasThatCutoffDay() {
        var asOf = LocalDate.parse("2026-02-10");
        when(externalCreditService.fetchActiveProfileIdsByCutoffDay(10)).thenReturn(List.of());

        var result = service.runAccountStatementGeneration(asOf);

        assertThat(result.eligibleProfiles()).isZero();
        assertThat(result.generated()).isZero();
        assertThat(result.skipped()).isZero();
        assertThat(result.failed()).isZero();
    }
}
