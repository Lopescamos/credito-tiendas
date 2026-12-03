package pe.edu.upc.center.creditotiendas.iam.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.upc.center.creditotiendas.iam.application.commandservices.AuthenticatedUser;
import pe.edu.upc.center.creditotiendas.iam.application.commandservices.UserCommandService;
import pe.edu.upc.center.creditotiendas.iam.application.internal.outboundservices.acl.ExternalStoreService;
import pe.edu.upc.center.creditotiendas.iam.domain.model.aggregates.User;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.SignInCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.EmailAddress;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.Roles;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.shared.interfaces.rest.GlobalExceptionHandler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test of {@link AuthenticationController}. The {@code /sign-in} endpoint is public,
 * so every test is anonymous; what varies is the {@link Result} the command service returns.
 */
@WebMvcTest(controllers = AuthenticationController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class AuthenticationControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private UserCommandService userCommandService;
    @MockitoBean private ExternalStoreService externalStoreService;

    @Test
    @WithAnonymousUser
    void returnsTokenForValidCredentials() throws Exception {
        var user = new User(new EmailAddress("ana@test.local"), "Ana", "Perez", "hash", Roles.STORE_ADMIN);
        user.setId(42L);
        user.assignToStore(10L);
        given(userCommandService.handle(any(SignInCommand.class))).willReturn(Result.success(new AuthenticatedUser(user, "jwt-token")));
        given(externalStoreService.fetchStoreTradeNameById(10L)).willReturn("Minimarket La Esquina");

        mockMvc.perform(post("/api/v1/authentication/sign-in")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "ana@test.local", "password": "Cambiar.2026"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.email").value("ana@test.local"))
                .andExpect(jsonPath("$.role").value("STORE_ADMIN"))
                .andExpect(jsonPath("$.stores[0].id").value(10))
                .andExpect(jsonPath("$.stores[0].tradeName").value("Minimarket La Esquina"))
                .andExpect(jsonPath("$.token").value("jwt-token"));
    }

    @Test
    @WithAnonymousUser
    void returns401WhenCredentialsAreInvalid() throws Exception {
        given(userCommandService.handle(any(SignInCommand.class))).willReturn(Result.failure(
                ApplicationError.unauthorized("Invalid email or password")));

        mockMvc.perform(post("/api/v1/authentication/sign-in")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "ana@test.local", "password": "wrong-password"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @WithAnonymousUser
    void returns403WhenAccountIsDeactivated() throws Exception {
        given(userCommandService.handle(any(SignInCommand.class))).willReturn(Result.failure(
                ApplicationError.forbidden("User", "User account is deactivated")));

        mockMvc.perform(post("/api/v1/authentication/sign-in")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "ana@test.local", "password": "Cambiar.2026"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @WithAnonymousUser
    void rejectsBlankEmailAsBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/authentication/sign-in")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "", "password": "Cambiar.2026"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
