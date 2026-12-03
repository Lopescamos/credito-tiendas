package pe.edu.upc.center.creditotiendas.iam.interfaces.rest.transform;

import pe.edu.upc.center.creditotiendas.iam.domain.model.aggregates.User;
import pe.edu.upc.center.creditotiendas.iam.interfaces.rest.resources.StoreSummaryResource;
import pe.edu.upc.center.creditotiendas.iam.interfaces.rest.resources.UserResource;

import java.util.List;

public class UserResourceFromEntityAssembler {
    public static UserResource toResourceFromEntity(User user, List<StoreSummaryResource> stores) {
        return new UserResource(
                user.getId(),
                user.getEmail().value(),
                user.getFirstName(),
                user.getLastName(),
                user.getRole().name(),
                user.isActive(),
                stores);
    }
}
