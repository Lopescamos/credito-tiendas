package pe.edu.upc.center.creditotiendas.iam.application.internal.commandservices;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pe.edu.upc.center.creditotiendas.iam.application.commandservices.AuthenticatedUser;
import pe.edu.upc.center.creditotiendas.iam.application.internal.outboundservices.acl.ExternalCreditService;
import pe.edu.upc.center.creditotiendas.iam.application.internal.outboundservices.acl.ExternalStoreService;
import pe.edu.upc.center.creditotiendas.iam.application.internal.outboundservices.hashing.HashingService;
import pe.edu.upc.center.creditotiendas.iam.application.internal.outboundservices.tokens.TokenService;
import pe.edu.upc.center.creditotiendas.iam.domain.model.aggregates.User;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.AssignUserToStoreCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.CreateUserCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.DeleteUserCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.SignInCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.UnassignUserFromStoreCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.UpdateUserStatusCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.EmailAddress;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.Roles;
import pe.edu.upc.center.creditotiendas.iam.domain.repositories.UserRepository;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link UserCommandServiceImpl}. Covers sign-in branches (unknown email,
 * wrong password, deactivated, happy path), user creation (role not assignable, duplicate email,
 * happy path), status update (system admin cannot be deactivated) and the store assignment flow
 * (store missing or deactivated, non-store-admin, already assigned, happy path, unassign).
 */
@ExtendWith(MockitoExtension.class)
class UserCommandServiceImplTest {

    @Mock private UserRepository userRepository;
    @Mock private HashingService hashingService;
    @Mock private TokenService tokenService;
    @Mock private ExternalStoreService externalStoreService;
    @Mock private ExternalCreditService externalCreditService;

    private UserCommandServiceImpl service;

    @BeforeEach
    void setUp() {
        when(hashingService.encode(anyString())).thenReturn("hashed");
        service = new UserCommandServiceImpl(userRepository, hashingService, tokenService, externalStoreService, externalCreditService);
    }

    // --- sign-in -----------------------------------------------------------------------------

    @Test
    void signInFailsWithUnauthorizedWhenEmailDoesNotExist() {
        when(userRepository.findByEmail(any(EmailAddress.class))).thenReturn(Optional.empty());

        var result = service.handle(new SignInCommand("missing@test.local", "whatever1"));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("UNAUTHORIZED");
        // still runs the matcher against the dummy hash to keep response time constant
        verify(hashingService).matches(eq("whatever1"), eq("hashed"));
    }

    @Test
    void signInFailsWithUnauthorizedWhenPasswordIsWrong() {
        var user = activeUser(1L, "ana@test.local", Roles.STORE_ADMIN);
        when(userRepository.findByEmail(new EmailAddress("ana@test.local"))).thenReturn(Optional.of(user));
        when(hashingService.matches("bad-password", user.getPasswordHash())).thenReturn(false);

        var result = service.handle(new SignInCommand("ana@test.local", "bad-password"));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void signInFailsWithForbiddenWhenUserIsDeactivated() {
        var user = activeUser(1L, "ana@test.local", Roles.STORE_ADMIN);
        user.deactivate();
        when(userRepository.findByEmail(new EmailAddress("ana@test.local"))).thenReturn(Optional.of(user));
        when(hashingService.matches("Cambiar.2026", user.getPasswordHash())).thenReturn(true);

        var result = service.handle(new SignInCommand("ana@test.local", "Cambiar.2026"));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("FORBIDDEN");
    }

    @Test
    void signInIssuesTokenForActiveUser() {
        var user = activeUser(42L, "ana@test.local", Roles.STORE_ADMIN);
        when(userRepository.findByEmail(new EmailAddress("ana@test.local"))).thenReturn(Optional.of(user));
        when(hashingService.matches("Cambiar.2026", user.getPasswordHash())).thenReturn(true);
        when(tokenService.generateToken("ana@test.local", 42L, "STORE_ADMIN")).thenReturn("jwt-token");

        var result = service.handle(new SignInCommand("ana@test.local", "Cambiar.2026"));

        assertThat(result.isSuccess()).isTrue();
        AuthenticatedUser authenticated = valueOf(result);
        assertThat(authenticated.token()).isEqualTo("jwt-token");
        assertThat(authenticated.user().getId()).isEqualTo(42L);
    }

    // --- create user -------------------------------------------------------------------------

    @Test
    void createUserRejectsSystemAdminRole() {
        var command = new CreateUserCommand("newadmin@test.local", "Sys", "Admin", "Cambiar.2026", Roles.SYSTEM_ADMIN);

        var result = service.handle(command);

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
        verify(userRepository, never()).save(any());
    }

    @Test
    void createUserFailsWhenEmailAlreadyExists() {
        var command = new CreateUserCommand("ana@test.local", "Ana", "Perez", "Cambiar.2026", Roles.CLIENT);
        when(userRepository.existsByEmail(new EmailAddress("ana@test.local"))).thenReturn(true);

        var result = service.handle(command);

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("USER_CONFLICT");
        verify(userRepository, never()).save(any());
    }

    @Test
    void createUserPersistsAndReturnsNewId() {
        var command = new CreateUserCommand("ana@test.local", "Ana", "Perez", "Cambiar.2026", Roles.CLIENT);
        when(userRepository.existsByEmail(new EmailAddress("ana@test.local"))).thenReturn(false);
        given(userRepository.save(any(User.class))).willAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(9L);
            return u;
        });

        var result = service.handle(command);

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result)).isEqualTo(9L);
    }

    // --- status update -----------------------------------------------------------------------

    @Test
    void updateStatusFailsWhenUserIsTheSystemAdmin() {
        var admin = activeUser(1L, "admin@test.local", Roles.SYSTEM_ADMIN);
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));

        var result = service.handle(new UpdateUserStatusCommand(1L, false));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateStatusDeactivatesANonSystemAdmin() {
        var client = activeUser(5L, "ana@test.local", Roles.CLIENT);
        when(userRepository.findById(5L)).thenReturn(Optional.of(client));
        given(userRepository.save(any(User.class))).willAnswer(i -> i.getArgument(0));

        var result = service.handle(new UpdateUserStatusCommand(5L, false));

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result).isActive()).isFalse();
    }

    // --- assign to store ---------------------------------------------------------------------

    @Test
    void assignToStoreFailsWhenStoreDoesNotExist() {
        when(externalStoreService.existsStore(10L)).thenReturn(false);

        var result = service.handle(new AssignUserToStoreCommand(1L, 10L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("STORE_NOT_FOUND");
    }

    @Test
    void assignToStoreFailsWhenStoreIsDeactivated() {
        when(externalStoreService.existsStore(10L)).thenReturn(true);
        when(externalStoreService.isStoreActive(10L)).thenReturn(false);

        var result = service.handle(new AssignUserToStoreCommand(1L, 10L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
    }

    @Test
    void assignToStoreFailsWhenUserIsNotAStoreAdmin() {
        when(externalStoreService.existsStore(10L)).thenReturn(true);
        when(externalStoreService.isStoreActive(10L)).thenReturn(true);
        when(userRepository.findById(1L)).thenReturn(Optional.of(activeUser(1L, "ana@test.local", Roles.CLIENT)));

        var result = service.handle(new AssignUserToStoreCommand(1L, 10L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
        assertThat(errorOf(result).details()).contains("STORE_ADMIN");
    }

    @Test
    void assignToStoreFailsWhenUserIsAlreadyLinkedToIt() {
        var user = activeUser(1L, "pedro@test.local", Roles.STORE_ADMIN);
        user.assignToStore(10L);
        when(externalStoreService.existsStore(10L)).thenReturn(true);
        when(externalStoreService.isStoreActive(10L)).thenReturn(true);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        var result = service.handle(new AssignUserToStoreCommand(1L, 10L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("USER_STORE_CONFLICT");
    }

    @Test
    void assignToStoreLinksTheStoreAdminAndPersistsIt() {
        var user = activeUser(1L, "pedro@test.local", Roles.STORE_ADMIN);
        when(externalStoreService.existsStore(10L)).thenReturn(true);
        when(externalStoreService.isStoreActive(10L)).thenReturn(true);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        given(userRepository.save(any(User.class))).willAnswer(i -> i.getArgument(0));

        var result = service.handle(new AssignUserToStoreCommand(1L, 10L));

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result).getActiveStoreIds()).containsExactly(10L);
    }

    @Test
    void unassignFailsWhenUserIsNotLinkedToTheStore() {
        var user = activeUser(1L, "pedro@test.local", Roles.STORE_ADMIN);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        var result = service.handle(new UnassignUserFromStoreCommand(1L, 10L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("USER_STORE_NOT_FOUND");
    }

    @Test
    void unassignDeactivatesTheExistingLink() {
        var user = activeUser(1L, "pedro@test.local", Roles.STORE_ADMIN);
        user.assignToStore(10L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        given(userRepository.save(any(User.class))).willAnswer(i -> i.getArgument(0));

        var result = service.handle(new UnassignUserFromStoreCommand(1L, 10L));

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result).getActiveStoreIds()).isEmpty();
    }

    // --- delete --------------------------------------------------------------------------------

    @Test
    void deleteFailsWhenUserDoesNotExist() {
        when(userRepository.findById(1L)).thenReturn(Optional.empty());

        var result = service.handle(new DeleteUserCommand(1L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("USER_NOT_FOUND");
    }

    @Test
    void deleteFailsWhenUserIsTheSystemAdmin() {
        var admin = activeUser(1L, "admin@test.local", Roles.SYSTEM_ADMIN);
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));

        var result = service.handle(new DeleteUserCommand(1L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
        verify(userRepository, never()).deleteById(any());
    }

    @Test
    void deleteFailsWhenUserStillHasStoreAssignments() {
        var user = activeUser(1L, "pedro@test.local", Roles.STORE_ADMIN);
        user.assignToStore(10L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        var result = service.handle(new DeleteUserCommand(1L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("USER_CONFLICT");
        verify(userRepository, never()).deleteById(any());
    }

    @Test
    void deleteFailsWhenUserStillHasCreditProfiles() {
        var user = activeUser(1L, "cliente@test.local", Roles.CLIENT);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(externalCreditService.hasCreditProfiles(1L)).thenReturn(true);

        var result = service.handle(new DeleteUserCommand(1L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("USER_CONFLICT");
        verify(userRepository, never()).deleteById(any());
    }

    @Test
    void deleteRemovesTheUserWhenNothingIsLinkedToIt() {
        var user = activeUser(1L, "cliente@test.local", Roles.CLIENT);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(externalCreditService.hasCreditProfiles(1L)).thenReturn(false);

        var result = service.handle(new DeleteUserCommand(1L));

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result)).isEqualTo(1L);
        verify(userRepository).deleteById(1L);
    }

    // --- helpers -----------------------------------------------------------------------------

    private static <T> ApplicationError errorOf(Result<T, ApplicationError> result) {
        return ((Result.Failure<T, ApplicationError>) result).error();
    }

    private static <T> T valueOf(Result<T, ApplicationError> result) {
        return ((Result.Success<T, ApplicationError>) result).value();
    }

    private static User activeUser(Long id, String email, Roles role) {
        var user = new User(new EmailAddress(email), "First", "Last", "hashed", role);
        user.setId(id);
        return user;
    }
}
