package pe.edu.upc.center.creditotiendas.billing.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.upc.center.creditotiendas.billing.application.queryservices.InstallmentQueryService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.Installment;
import pe.edu.upc.center.creditotiendas.billing.domain.model.queries.GetInstallmentsByCreditSaleIdQuery;
import pe.edu.upc.center.creditotiendas.billing.domain.model.queries.GetInstallmentsDueTodayByStoreIdQuery;
import pe.edu.upc.center.creditotiendas.billing.domain.model.valueobjects.InstallmentStatuses;
import pe.edu.upc.center.creditotiendas.creditmanagement.infrastructure.security.CreditAuthorization;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = InstallmentsController.class)
@Import(InstallmentsControllerTest.MethodSecurityConfig.class)
class InstallmentsControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private InstallmentQueryService installmentQueryService;
    @MockitoBean(name = "creditAuthorization") private CreditAuthorization creditAuthorization;

    @Test
    @WithMockUser(roles = "CLIENT")
    void listsInstallmentsOfASaleWhenAllowed() throws Exception {
        given(creditAuthorization.canAccessSale(any(), eq(99L))).willReturn(true);
        given(installmentQueryService.handle(any(GetInstallmentsByCreditSaleIdQuery.class))).willReturn(List.of(installment()));

        mockMvc.perform(get("/api/v1/credit-sales/99/installments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void rejectsInstallmentsOfASaleWhenNotAllowed() throws Exception {
        given(creditAuthorization.canAccessSale(any(), any())).willReturn(false);

        mockMvc.perform(get("/api/v1/credit-sales/99/installments"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void listsInstallmentsDueTodayForTheStoreAdmin() throws Exception {
        given(creditAuthorization.canManageStore(any(), eq(5L))).willReturn(true);
        given(installmentQueryService.handle(any(GetInstallmentsDueTodayByStoreIdQuery.class))).willReturn(List.of());

        mockMvc.perform(get("/api/v1/stores/5/installments-due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void rejectsInstallmentsDueForClients() throws Exception {
        given(creditAuthorization.canManageStore(any(), any())).willReturn(false);

        mockMvc.perform(get("/api/v1/stores/5/installments-due"))
                .andExpect(status().isForbidden());
    }

    private Installment installment() {
        var i = new Installment(99L, 1L, 1, LocalDate.parse("2026-01-15"),
                new BigDecimal("80.00"), new BigDecimal("20.00"),
                new BigDecimal("100.00"), new BigDecimal("0.00"));
        i.setId(10L);
        i.setStatus(InstallmentStatuses.PENDING);
        return i;
    }
}
