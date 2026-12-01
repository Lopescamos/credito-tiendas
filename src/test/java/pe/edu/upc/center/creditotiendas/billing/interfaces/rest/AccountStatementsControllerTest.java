package pe.edu.upc.center.creditotiendas.billing.interfaces.rest;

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
import pe.edu.upc.center.creditotiendas.billing.application.queryservices.AccountStatementQueryService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.AccountStatement;
import pe.edu.upc.center.creditotiendas.billing.domain.model.queries.GetAccountStatementByIdQuery;
import pe.edu.upc.center.creditotiendas.billing.domain.model.queries.GetAccountStatementsByCreditProfileIdQuery;
import pe.edu.upc.center.creditotiendas.billing.infrastructure.security.BillingAuthorization;
import pe.edu.upc.center.creditotiendas.creditmanagement.infrastructure.security.CreditAuthorization;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AccountStatementsController.class)
@Import(AccountStatementsControllerTest.MethodSecurityConfig.class)
class AccountStatementsControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AccountStatementQueryService accountStatementQueryService;
    @MockitoBean(name = "creditAuthorization") private CreditAuthorization creditAuthorization;
    @MockitoBean(name = "billingAuthorization") private BillingAuthorization billingAuthorization;

    @Test
    @WithMockUser(roles = "CLIENT")
    void listsStatementsOfTheProfileWhenAllowed() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(true);
        given(accountStatementQueryService.handle(any(GetAccountStatementsByCreditProfileIdQuery.class)))
                .willReturn(List.of(sampleStatement()));

        mockMvc.perform(get("/api/v1/credit-profiles/1/account-statements"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].period").value("2026-01"));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void rejectsStatementsOfSomeoneElsesProfile() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(false);

        mockMvc.perform(get("/api/v1/credit-profiles/1/account-statements"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void returnsSingleStatement() throws Exception {
        given(billingAuthorization.canAccessAccountStatement(any(), any())).willReturn(true);
        given(accountStatementQueryService.handle(any(GetAccountStatementByIdQuery.class)))
                .willReturn(Optional.of(sampleStatement()));

        mockMvc.perform(get("/api/v1/account-statements/55"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(55));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void rejectsAccessToSomeoneElsesStatement() throws Exception {
        given(billingAuthorization.canAccessAccountStatement(any(), any())).willReturn(false);

        mockMvc.perform(get("/api/v1/account-statements/55"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void returns404WhenStatementVanishesAfterAuthorization() throws Exception {
        given(billingAuthorization.canAccessAccountStatement(any(), any())).willReturn(true);
        given(accountStatementQueryService.handle(any(GetAccountStatementByIdQuery.class)))
                .willReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/account-statements/55"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void rejectsAnonymousOnSingleStatement() throws Exception {
        mockMvc.perform(get("/api/v1/account-statements/55"))
                .andExpect(status().isUnauthorized());
    }

    private AccountStatement sampleStatement() {
        var s = new AccountStatement(1L, YearMonth.of(2026, 1), LocalDate.parse("2026-01-31"),
                new BigDecimal("0.00"), new BigDecimal("100.00"), new BigDecimal("0.00"),
                new BigDecimal("0.00"), new BigDecimal("0.00"), new BigDecimal("100.00"), List.of());
        s.setId(55L);
        return s;
    }
}
