package pe.edu.upc.center.creditotiendas.billing.application.internal.commandservices;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.AccountStatementBatchResult;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.AccountStatementCommandService;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.BillingJobsCommandService;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.InstallmentCommandService;
import pe.edu.upc.center.creditotiendas.billing.application.internal.outboundservices.acl.ExternalCreditService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.commands.GenerateAccountStatementCommand;
import pe.edu.upc.center.creditotiendas.billing.domain.model.commands.MarkOverdueInstallmentsCommand;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;

import java.time.LocalDate;
import java.time.YearMonth;

@Slf4j
@Service
public class BillingJobsCommandServiceImpl implements BillingJobsCommandService {

    private static final String ACCOUNT_STATEMENT_CONFLICT_CODE = "ACCOUNT_STATEMENT_CONFLICT";

    private final InstallmentCommandService installmentCommandService;
    private final AccountStatementCommandService accountStatementCommandService;
    private final ExternalCreditService externalCreditService;

    public BillingJobsCommandServiceImpl(InstallmentCommandService installmentCommandService,
                                         AccountStatementCommandService accountStatementCommandService,
                                         ExternalCreditService externalCreditService) {
        this.installmentCommandService = installmentCommandService;
        this.accountStatementCommandService = accountStatementCommandService;
        this.externalCreditService = externalCreditService;
    }

    @Override
    public int runOverdueSweep(LocalDate asOf) {
        try {
            return installmentCommandService.handle(new MarkOverdueInstallmentsCommand(asOf));
        } catch (Exception e) {
            log.error("Overdue sweep failed for {}", asOf, e);
            return 0;
        }
    }

    @Override
    public AccountStatementBatchResult runAccountStatementGeneration(LocalDate asOf) {
        var cutoffDay = asOf.getDayOfMonth();
        var period = YearMonth.from(asOf);
        var profileIds = externalCreditService.fetchActiveProfileIdsByCutoffDay(cutoffDay);
        var generated = 0;
        var skipped = 0;
        var failed = 0;
        for (var profileId : profileIds) {
            try {
                var result = accountStatementCommandService.handle(new GenerateAccountStatementCommand(profileId, period));
                if (result.isSuccess()) {
                    generated++;
                } else if (result instanceof Result.Failure<?, ApplicationError> failure
                        && ACCOUNT_STATEMENT_CONFLICT_CODE.equals(failure.error().code())) {
                    skipped++;
                } else {
                    failed++;
                    log.error("Account statement failed for profile {} period {}", profileId, period);
                }
            } catch (Exception e) {
                failed++;
                log.error("Account statement failed for profile {} period {}", profileId, period, e);
            }
        }
        return new AccountStatementBatchResult(profileIds.size(), generated, skipped, failed);
    }
}
