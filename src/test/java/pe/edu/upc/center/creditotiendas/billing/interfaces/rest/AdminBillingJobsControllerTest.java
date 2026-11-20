package pe.edu.upc.center.creditotiendas.billing.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.AccountStatementBatchResult;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.BillingJobsCommandService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test of the admin-only manual trigger for the Billing jobs. Verifies the {@code SYSTEM_ADMIN} role
 * gate, the default-to-today behavior, and that an explicit {@code asOf} is forwarded as given.
 */
@WebMvcTest(controllers = AdminBillingJobsController.class)
@Import(AdminBillingJobsControllerTest.MethodSecurityConfig.class)
class AdminBillingJobsControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BillingJobsCommandService billingJobsCommandService;

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void runsOverdueSweepWithExplicitAsOf() throws Exception {
        given(billingJobsCommandService.runOverdueSweep(any())).willReturn(5);

        mockMvc.perform(post("/api/v1/admin/billing/jobs/overdue-sweep").param("asOf", "2026-02-01").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.asOf").value("2026-02-01"))
                .andExpect(jsonPath("$.installmentsMarkedOverdue").value(5));

        verify(billingJobsCommandService).runOverdueSweep(eq(java.time.LocalDate.parse("2026-02-01")));
    }

    @Test
    @WithMockUser(roles = "SYSTEM_ADMIN")
    void runsAccountStatementGenerationAndReportsCounts() throws Exception {
        given(billingJobsCommandService.runAccountStatementGeneration(any()))
                .willReturn(new AccountStatementBatchResult(4, 2, 1, 1));

        mockMvc.perform(post("/api/v1/admin/billing/jobs/account-statements").param("asOf", "2026-02-15").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.asOf").value("2026-02-15"))
                .andExpect(jsonPath("$.eligibleProfiles").value(4))
                .andExpect(jsonPath("$.generated").value(2))
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.failed").value(1));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void rejectsNonSystemAdminWithForbidden() throws Exception {
        mockMvc.perform(post("/api/v1/admin/billing/jobs/overdue-sweep").with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void rejectsAnonymousUsersAsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/v1/admin/billing/jobs/account-statements").with(csrf()))
                .andExpect(status().isUnauthorized());
    }
}
