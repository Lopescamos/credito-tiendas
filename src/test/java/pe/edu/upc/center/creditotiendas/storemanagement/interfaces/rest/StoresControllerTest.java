package pe.edu.upc.center.creditotiendas.storemanagement.interfaces.rest;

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
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.shared.interfaces.rest.GlobalExceptionHandler;
import pe.edu.upc.center.creditotiendas.storemanagement.application.commandservices.StoreCommandService;
import pe.edu.upc.center.creditotiendas.storemanagement.application.queryservices.StoreQueryService;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Store;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateStoreCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.UpdateStoreStatusCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.queries.GetStoreByIdQuery;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test of {@link StoresController}. The write endpoints are reserved for
 * {@code SYSTEM_ADMIN} (US-13); {@code GET /stores/{id}} is open to any authenticated user.
 */
@WebMvcTest(controllers = StoresController.class)
@Import({StoresControllerTest.MethodSecurityConfig.class, GlobalExceptionHandler.class})
class StoresControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private StoreCommandService storeCommandService;
    @MockitoBean private StoreQueryService storeQueryService;

    private static final String CREATE_STORE_BODY = """
            {
              "ruc": "20601234567",
              "legalName": "Bodega Don Lucho S.A.C.",
              "tradeName": "Bodega Don Lucho",
              "address": "Av. Los Olivos 123",
              "phone": "987654321"
            }
            """;

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void systemAdminCreatesStore() throws Exception {
        given(storeCommandService.handle(any(CreateStoreCommand.class))).willReturn(Result.success(55L));
        given(storeQueryService.handle(any(GetStoreByIdQuery.class))).willReturn(Optional.of(sampleStore(55L)));

        mockMvc.perform(post("/api/v1/stores")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_STORE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(55))
                .andExpect(jsonPath("$.ruc").value("20601234567"));
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void duplicateRucMapsToConflict() throws Exception {
        given(storeCommandService.handle(any(CreateStoreCommand.class))).willReturn(Result.failure(
                ApplicationError.conflict("Store", "A store with RUC '20601234567' already exists")));

        mockMvc.perform(post("/api/v1/stores")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_STORE_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STORE_CONFLICT"));
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void invalidRucFormatIs400() throws Exception {
        mockMvc.perform(post("/api/v1/stores")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_STORE_BODY.replace("20601234567", "123")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminCannotCreateStore() throws Exception {
        mockMvc.perform(post("/api/v1/stores")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_STORE_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void anonymousCannotCreateStore() throws Exception {
        mockMvc.perform(post("/api/v1/stores")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_STORE_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void anyAuthenticatedUserCanReadStoreById() throws Exception {
        given(storeQueryService.handle(any(GetStoreByIdQuery.class))).willReturn(Optional.of(sampleStore(1L)));

        mockMvc.perform(get("/api/v1/stores/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void getStoreByIdReturns404WhenMissing() throws Exception {
        given(storeQueryService.handle(any(GetStoreByIdQuery.class))).willReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/stores/999"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void systemAdminUpdatesStoreStatus() throws Exception {
        var store = sampleStore(1L);
        store.deactivate();
        given(storeCommandService.handle(any(UpdateStoreStatusCommand.class))).willReturn(Result.success(store));

        mockMvc.perform(patch("/api/v1/stores/1/status")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"active": false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    private static Store sampleStore(Long id) {
        var store = new Store(new CreateStoreCommand("20601234567", "Bodega Don Lucho S.A.C.",
                "Bodega Don Lucho", "Av. Los Olivos 123", "987654321"));
        store.setId(id);
        return store;
    }
}
