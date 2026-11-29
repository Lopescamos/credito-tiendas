package pe.edu.upc.center.creditotiendas.billing.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.PaymentCommandService;
import pe.edu.upc.center.creditotiendas.billing.application.queryservices.InstallmentQueryService;
import pe.edu.upc.center.creditotiendas.billing.application.queryservices.PaymentQueryService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.queries.GetPaymentDueByCreditProfileIdQuery;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.Payment;
import pe.edu.upc.center.creditotiendas.billing.domain.model.valueobjects.InstallmentPaymentDue;
import pe.edu.upc.center.creditotiendas.billing.domain.model.valueobjects.PaymentMethods;
import pe.edu.upc.center.creditotiendas.creditmanagement.infrastructure.security.CreditAuthorization;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.shared.interfaces.rest.GlobalExceptionHandler;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test of {@link PaymentsController}. Covers the three endpoints, the authorization gate
 * via {@code @creditAuthorization}, and the {@code Result.failure(..)} to HTTP status mapping
 * routed by the shared {@link GlobalExceptionHandler}.
 */
@WebMvcTest(controllers = PaymentsController.class)
@Import({PaymentsControllerTest.MethodSecurityConfig.class, GlobalExceptionHandler.class})
class PaymentsControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PaymentCommandService paymentCommandService;
    @MockitoBean private PaymentQueryService paymentQueryService;
    @MockitoBean private InstallmentQueryService installmentQueryService;
    @MockitoBean(name = "creditAuthorization") private CreditAuthorization creditAuthorization;

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void returnsBreakdownOfPaymentDue() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(true);
        given(installmentQueryService.handle(any(GetPaymentDueByCreditProfileIdQuery.class))).willReturn(List.of(new InstallmentPaymentDue(
                10L, 1, LocalDate.parse("2026-01-15"), 0,
                BigDecimal.ZERO, new BigDecimal("20.00"), new BigDecimal("80.00"), new BigDecimal("100.00"))));

        mockMvc.perform(get("/api/v1/credit-profiles/1/payment-due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].installmentId").value(10))
                .andExpect(jsonPath("$[0].total").value(100.00));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void rejectsPaymentDueWhenAuthorizationFails() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(false);

        mockMvc.perform(get("/api/v1/credit-profiles/1/payment-due"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void registersAPayment() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(true);
        var payment = new Payment(1L, new BigDecimal("100.00"), LocalDate.parse("2026-01-15"),
                PaymentMethods.CASH, "V-1", List.of());
        payment.setId(5L);
        payment.setRegisteredAt(Instant.parse("2026-01-15T12:00:00Z"));
        given(paymentCommandService.handle(any())).willReturn(Result.success(payment));

        mockMvc.perform(post("/api/v1/credit-profiles/1/payments")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "installmentIds": [10],
                                  "paymentDate": "2026-01-15",
                                  "paymentMethod": "CASH",
                                  "reference": "V-1"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.totalAmount").value(100.00));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void mapsBusinessRuleFailureTo422() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(true);
        given(paymentCommandService.handle(any())).willReturn(Result.failure(
                ApplicationError.businessRuleViolation("Installment", "Installment 10 is already paid")));

        mockMvc.perform(post("/api/v1/credit-profiles/1/payments")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "installmentIds": [10],
                                  "paymentDate": "2026-01-15",
                                  "paymentMethod": "CASH"
                                }
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void rejectsEmptyInstallmentIdsAsBadRequest() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(true);

        mockMvc.perform(post("/api/v1/credit-profiles/1/payments")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "installmentIds": [],
                                  "paymentDate": "2026-01-15",
                                  "paymentMethod": "CASH"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    @WithAnonymousUser
    void rejectsAnonymousPaymentPost() throws Exception {
        mockMvc.perform(post("/api/v1/credit-profiles/1/payments")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void listsPaymentHistoryWhenClientOwnsProfile() throws Exception {
        given(creditAuthorization.canAccessProfile(any(), any())).willReturn(true);
        given(paymentQueryService.handle(any())).willReturn(List.of());

        mockMvc.perform(get("/api/v1/credit-profiles/1/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }
}
