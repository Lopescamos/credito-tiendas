package pe.edu.upc.center.creditotiendas.iam.application.internal.outboundservices.acl;

import org.springframework.stereotype.Service;
import pe.edu.upc.center.creditotiendas.creditmanagement.interfaces.acl.CreditManagementContextFacade;

/**
 * IAM's view of Credit Management: whether a user still has credit profiles, so a hard-delete
 * never orphans their sales/billing history.
 *
 * <p>Explicit bean name: Billing and Store Management each have their own {@code ExternalCreditService}.</p>
 */
@Service("iamExternalCreditService")
public class ExternalCreditService {

    private final CreditManagementContextFacade creditManagementContextFacade;

    public ExternalCreditService(CreditManagementContextFacade creditManagementContextFacade) {
        this.creditManagementContextFacade = creditManagementContextFacade;
    }

    public boolean hasCreditProfiles(Long userId) {
        return creditManagementContextFacade.hasCreditProfilesForUser(userId);
    }
}
