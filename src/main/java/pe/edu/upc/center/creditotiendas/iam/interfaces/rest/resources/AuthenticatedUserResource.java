package pe.edu.upc.center.creditotiendas.iam.interfaces.rest.resources;

import java.util.List;

/**
 * Sign-in response. {@code stores} lets a store admin pick the store to work on, with its
 * display name so the frontend never has to show a bare id.
 */
public record AuthenticatedUserResource(
        Long id,
        String email,
        String firstName,
        String lastName,
        String role,
        List<StoreSummaryResource> stores,
        String token) {
}
