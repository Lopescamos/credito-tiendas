package pe.edu.upc.center.creditotiendas.iam.domain.model.commands;

/**
 * Permanently removes a user. Rejected (409) if the user still has store assignments or credit
 * profiles, so no orphaned data is ever left behind; the system admin can never be deleted this
 * way either. Deactivating via {@link UpdateUserStatusCommand} is the reversible alternative.
 */
public record DeleteUserCommand(Long userId) {
    public DeleteUserCommand {
        userId = UserCommandRules.requireId(userId, "userId");
    }
}
