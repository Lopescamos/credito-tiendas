package pe.edu.upc.center.creditotiendas.audit.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.upc.center.creditotiendas.audit.application.queryservices.OperationLogQueryService;
import pe.edu.upc.center.creditotiendas.audit.domain.model.aggregates.OperationLog;
import pe.edu.upc.center.creditotiendas.audit.domain.model.commands.RegisterOperationCommand;
import pe.edu.upc.center.creditotiendas.audit.domain.model.queries.GetOperationLogsQuery;
import pe.edu.upc.center.creditotiendas.audit.domain.model.valueobjects.OperationActions;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test of the audit controller. Verifies filter mapping into
 * {@link GetOperationLogsQuery} and the {@code SYSTEM_ADMIN} role gate.
 */
@WebMvcTest(controllers = OperationLogsController.class)
@Import(OperationLogsControllerTest.MethodSecurityConfig.class)
class OperationLogsControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OperationLogQueryService operationLogQueryService;

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void listsLogsWithoutFiltersForSystemAdmin() throws Exception {
        given(operationLogQueryService.handle(any())).willReturn(List.of(
                sampleLog(1L, OperationActions.CREATE, "Product", 10L)));

        mockMvc.perform(get("/api/v1/operation-logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].action").value("CREATE"))
                .andExpect(jsonPath("$[0].entity").value("Product"))
                .andExpect(jsonPath("$[0].entityId").value(10));
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void forwardsEveryFilterToTheQueryService() throws Exception {
        given(operationLogQueryService.handle(any())).willReturn(List.of());
        var from = Instant.parse("2026-01-01T00:00:00Z");
        var to = Instant.parse("2026-01-31T23:59:59Z");

        mockMvc.perform(get("/api/v1/operation-logs")
                        .param("userId", "7")
                        .param("action", "SIGN_IN")
                        .param("entity", "User")
                        .param("from", from.toString())
                        .param("to", to.toString()))
                .andExpect(status().isOk());

        verify(operationLogQueryService).handle(argThat(query ->
                query.userId().equals(7L)
                        && query.action() == OperationActions.SIGN_IN
                        && "User".equals(query.entity())
                        && from.equals(query.from())
                        && to.equals(query.to())));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void rejectsNonSystemAdminWithForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/operation-logs"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void rejectsAnonymousUsersAsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/operation-logs"))
                .andExpect(status().isUnauthorized());
    }

    private OperationLog sampleLog(Long userId, OperationActions action, String entity, Long entityId) {
        var log = new OperationLog(new RegisterOperationCommand(userId, action, entity, entityId,
                "detail", "127.0.0.1", Instant.parse("2026-01-10T12:00:00Z")));
        log.setId(100L);
        return log;
    }
}
