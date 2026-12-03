package pe.edu.upc.center.creditotiendas.iam.interfaces.rest.transform;

import pe.edu.upc.center.creditotiendas.iam.application.commandservices.AuthenticatedUser;
import pe.edu.upc.center.creditotiendas.iam.interfaces.rest.resources.AuthenticatedUserResource;
import pe.edu.upc.center.creditotiendas.iam.interfaces.rest.resources.StoreSummaryResource;

import java.util.List;

public class AuthenticatedUserResourceFromEntityAssembler {
    public static AuthenticatedUserResource toResourceFromEntity(AuthenticatedUser authenticatedUser, List<StoreSummaryResource> stores) {
        var user = authenticatedUser.user();
        return new AuthenticatedUserResource(
                user.getId(),
                user.getEmail().value(),
                user.getFirstName(),
                user.getLastName(),
                user.getRole().name(),
                stores,
                authenticatedUser.token());
    }
}
