package pe.edu.upc.center.creditotiendas.billing.infrastructure.security;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import pe.edu.upc.center.creditotiendas.billing.application.queryservices.AccountStatementQueryService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.AccountStatement;
import pe.edu.upc.center.creditotiendas.billing.domain.model.queries.GetAccountStatementByIdQuery;
import pe.edu.upc.center.creditotiendas.creditmanagement.infrastructure.security.CreditAuthorization;

/**
 * Multi-tenant authorization rules for Billing entities reached by their own id (without the
 * owning credit profile in the URL), used from controllers as
 * {@code @PreAuthorize("@billingAuthorization.canAccessAccountStatement(authentication, #accountStatementId)")}.
 *
 * <p>Resolves the statement's {@code creditProfileId} and delegates the actual ownership rule to
 * {@link CreditAuthorization#canAccessProfile}, the same bean Billing's other controllers
 * (Payments, Installments) already reference directly for this purpose.</p>
 */
@Component("billingAuthorization")
public class BillingAuthorization {

    private final AccountStatementQueryService accountStatementQueryService;
    private final CreditAuthorization creditAuthorization;

    public BillingAuthorization(AccountStatementQueryService accountStatementQueryService,
                                 CreditAuthorization creditAuthorization) {
        this.accountStatementQueryService = accountStatementQueryService;
        this.creditAuthorization = creditAuthorization;
    }

    public boolean canAccessAccountStatement(Authentication authentication, Long accountStatementId) {
        return accountStatementId != null && accountStatementQueryService
                .handle(new GetAccountStatementByIdQuery(accountStatementId))
                .map(AccountStatement::getCreditProfileId)
                .map(creditProfileId -> creditAuthorization.canAccessProfile(authentication, creditProfileId))
                .orElse(false);
    }
}
