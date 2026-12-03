package pe.edu.upc.center.creditotiendas.iam.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.upc.center.creditotiendas.iam.application.commandservices.UserCommandService;
import pe.edu.upc.center.creditotiendas.iam.application.internal.outboundservices.acl.ExternalStoreService;
import pe.edu.upc.center.creditotiendas.iam.application.queryservices.UserQueryService;
import pe.edu.upc.center.creditotiendas.iam.domain.model.aggregates.User;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.EmailAddress;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.Roles;
import pe.edu.upc.center.creditotiendas.iam.infrastructure.security.IamAuthorization;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.shared.interfaces.rest.GlobalExceptionHandler;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test of {@link UsersController}. The focus is the authorization layer: the
 * {@code SYSTEM_ADMIN} role guard on most endpoints and the dual gate on {@code POST /users}
 * through {@link IamAuthorization#canCreateUserWithRole}, which lets a store admin register
 * their own customers (US-04) but never another store admin.
 */
@WebMvcTest(controllers = UsersController.class)
@Import({UsersControllerTest.MethodSecurityConfig.class, GlobalExceptionHandler.class, IamAuthorization.class})
class UsersControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private UserCommandService userCommandService;
    @MockitoBean private UserQueryService userQueryService;
    @MockitoBean private ExternalStoreService externalStoreService;

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void systemAdminCanCreateAStoreAdmin() throws Exception {
        given(userCommandService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.commands.CreateUserCommand.class)))
                .willReturn(Result.success(7L));
        given(userQueryService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.queries.GetUserByIdQuery.class)))
                .willReturn(Optional.of(sampleUser(7L, Roles.STORE_ADMIN)));

        mockMvc.perform(post("/api/v1/users")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createUserJson("STORE_ADMIN")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(7));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminCanRegisterAClient() throws Exception {
        given(userCommandService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.commands.CreateUserCommand.class)))
                .willReturn(Result.success(11L));
        given(userQueryService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.queries.GetUserByIdQuery.class)))
                .willReturn(Optional.of(sampleUser(11L, Roles.CLIENT)));

        mockMvc.perform(post("/api/v1/users")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createUserJson("CLIENT")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(11));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminCannotCreateAnotherStoreAdmin() throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createUserJson("STORE_ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void clientCannotCreateAnyUser() throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createUserJson("CLIENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void anonymousCannotCreateAUser() throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createUserJson("CLIENT")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void systemAdminCanUpdateUserStatus() throws Exception {
        given(userCommandService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.commands.UpdateUserStatusCommand.class)))
                .willReturn(Result.success(sampleUser(5L, Roles.CLIENT)));

        mockMvc.perform(patch("/api/v1/users/5/status")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"active": false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminCannotUpdateUserStatus() throws Exception {
        mockMvc.perform(patch("/api/v1/users/5/status")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"active": false}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void updateStatusMapsBusinessRuleFailureTo422() throws Exception {
        given(userCommandService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.commands.UpdateUserStatusCommand.class)))
                .willReturn(Result.failure(ApplicationError.businessRuleViolation(
                        "User", "User 1 is the system admin and cannot be activated or deactivated")));

        mockMvc.perform(patch("/api/v1/users/1/status")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"active": false}
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void systemAdminCanDeleteAUserWithNothingLinkedToIt() throws Exception {
        given(userCommandService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.commands.DeleteUserCommand.class)))
                .willReturn(Result.success(9L));

        mockMvc.perform(delete("/api/v1/users/9").with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void deleteMapsConflictFailureTo409() throws Exception {
        given(userCommandService.handle(any(pe.edu.upc.center.creditotiendas.iam.domain.model.commands.DeleteUserCommand.class)))
                .willReturn(Result.failure(ApplicationError.conflict(
                        "User", "User 9 still has store assignments and cannot be deleted")));

        mockMvc.perform(delete("/api/v1/users/9").with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_CONFLICT"));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminCannotDeleteAUser() throws Exception {
        mockMvc.perform(delete("/api/v1/users/9").with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void anonymousCannotDeleteAUser() throws Exception {
        mockMvc.perform(delete("/api/v1/users/9").with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    private static String createUserJson(String role) {
        return """
                {
                  "email": "nuevo@test.local",
                  "firstName": "Nuevo",
                  "lastName": "Usuario",
                  "password": "Cambiar.2026",
                  "role": "%s"
                }
                """.formatted(role);
    }

    private static User sampleUser(Long id, Roles role) {
        var user = new User(new EmailAddress("nuevo@test.local"), "Nuevo", "Usuario", "hash", role);
        user.setId(id);
        return user;
    }
}
