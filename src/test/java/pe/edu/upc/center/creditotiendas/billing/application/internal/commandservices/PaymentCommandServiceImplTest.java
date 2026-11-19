package pe.edu.upc.center.creditotiendas.billing.application.internal.commandservices;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import pe.edu.upc.center.creditotiendas.billing.application.internal.outboundservices.acl.ExternalCreditService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.Installment;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.LateFee;
import pe.edu.upc.center.creditotiendas.billing.domain.model.aggregates.Payment;
import pe.edu.upc.center.creditotiendas.billing.domain.model.commands.RegisterPaymentCommand;
import pe.edu.upc.center.creditotiendas.billing.domain.model.valueobjects.InstallmentStatuses;
import pe.edu.upc.center.creditotiendas.billing.domain.model.valueobjects.PaymentMethods;
import pe.edu.upc.center.creditotiendas.billing.domain.repositories.InstallmentRepository;
import pe.edu.upc.center.creditotiendas.billing.domain.repositories.LateFeeRepository;
import pe.edu.upc.center.creditotiendas.billing.domain.repositories.PaymentRepository;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.creditmanagement.application.queryservices.CreditSaleQueryService;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.aggregates.CreditSale;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.queries.GetCreditSaleByIdQuery;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.LateInterestRate;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.RateTypes;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.TransactionStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link PaymentCommandServiceImpl} — the registered-payment flow of US-05/US-10.
 * Focuses on the branching that decides success vs. {@code Result.failure(..)}: missing
 * installments, cross-sale selection, wrong profile, already-paid installments, missing sale, and
 * the happy path (on-time payment flipping the sale to {@code PAID_ON_TIME}).
 */
@ExtendWith(MockitoExtension.class)
class PaymentCommandServiceImplTest {

    @Mock private PaymentRepository paymentRepository;
    @Mock private InstallmentRepository installmentRepository;
    @Mock private LateFeeRepository lateFeeRepository;
    @Mock private CreditSaleQueryService creditSaleQueryService;
    @Mock private ExternalCreditService externalCreditService;

    @InjectMocks private PaymentCommandServiceImpl service;

    private CreditSale sale;

    @BeforeEach
    void setUp() {
        sale = new CreditSale();
        sale.setId(777L);
        sale.setLateInterestRateSnapshot(new LateInterestRate(new BigDecimal("0.0000000"), RateTypes.EFFECTIVE));
    }

    @Test
    void failsWhenAnInstallmentIsMissing() {
        var command = new RegisterPaymentCommand(1L, List.of(10L, 11L), LocalDate.parse("2026-02-01"),
                PaymentMethods.CASH, null);
        when(installmentRepository.findAllByIds(command.installmentIds()))
                .thenReturn(List.of(installment(10L, 777L, 1L, 1, "2026-01-15")));

        var result = service.handle(command);

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("INSTALLMENT_NOT_FOUND");
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void failsWhenInstallmentsBelongToDifferentSales() {
        var command = new RegisterPaymentCommand(1L, List.of(10L, 11L), LocalDate.parse("2026-02-01"),
                PaymentMethods.CASH, null);
        when(installmentRepository.findAllByIds(command.installmentIds())).thenReturn(List.of(
                installment(10L, 777L, 1L, 1, "2026-01-15"),
                installment(11L, 888L, 1L, 1, "2026-01-15")));

        var result = service.handle(command);

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
        assertThat(errorOf(result).details()).contains("one credit sale");
    }

    @Test
    void failsWhenInstallmentDoesNotBelongToTheProfile() {
        var command = new RegisterPaymentCommand(1L, List.of(10L), LocalDate.parse("2026-02-01"),
                PaymentMethods.CASH, null);
        when(installmentRepository.findAllByIds(command.installmentIds()))
                .thenReturn(List.of(installment(10L, 777L, 99L, 1, "2026-01-15")));

        var result = service.handle(command);

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
        assertThat(errorOf(result).details()).contains("does not belong to credit profile");
    }

    @Test
    void failsWhenAnInstallmentIsAlreadyPaid() {
        var command = new RegisterPaymentCommand(1L, List.of(10L), LocalDate.parse("2026-02-01"),
                PaymentMethods.CASH, null);
        var paid = installment(10L, 777L, 1L, 1, "2026-01-15");
        paid.setStatus(InstallmentStatuses.PAID_ON_TIME);
        when(installmentRepository.findAllByIds(command.installmentIds())).thenReturn(List.of(paid));

        var result = service.handle(command);

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).details()).contains("already paid");
    }

    @Test
    void failsWhenTheSaleDoesNotExist() {
        var command = new RegisterPaymentCommand(1L, List.of(10L), LocalDate.parse("2026-02-01"),
                PaymentMethods.CASH, null);
        when(installmentRepository.findAllByIds(command.installmentIds()))
                .thenReturn(List.of(installment(10L, 777L, 1L, 1, "2026-01-15")));
        when(creditSaleQueryService.handle(any(GetCreditSaleByIdQuery.class))).thenReturn(Optional.empty());

        var result = service.handle(command);

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("CREDIT_SALE_NOT_FOUND");
    }

    @Test
    void registersAnOnTimePaymentAndMarksTheSalePaidOnTime() {
        var command = new RegisterPaymentCommand(1L, List.of(10L), LocalDate.parse("2026-01-15"),
                PaymentMethods.CASH, "V-001");
        var inst = installment(10L, 777L, 1L, 1, "2026-01-15");
        when(installmentRepository.findAllByIds(command.installmentIds())).thenReturn(List.of(inst));
        when(creditSaleQueryService.handle(any(GetCreditSaleByIdQuery.class))).thenReturn(Optional.of(sale));
        given(paymentRepository.save(any(Payment.class))).willAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            p.setId(5L);
            return p;
        });
        when(installmentRepository.existsAnyUnpaidByCreditSaleId(777L)).thenReturn(false);
        when(installmentRepository.existsAnyPaidLateByCreditSaleId(777L)).thenReturn(false);

        var result = service.handle(command);

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result).getId()).isEqualTo(5L);
        assertThat(valueOf(result).getTotalAmount())
                .isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(inst.getStatus()).isEqualTo(InstallmentStatuses.PAID_ON_TIME);
        verify(lateFeeRepository, never()).save(any(LateFee.class));
        verify(externalCreditService).markCreditSaleAsPaidOnTime(777L);
        verify(externalCreditService, never()).markCreditSaleAsPaidLate(anyLong());
    }

    @Test
    void doesNotNotifyCreditWhenOtherInstallmentsOfTheSaleAreStillUnpaid() {
        var command = new RegisterPaymentCommand(1L, List.of(10L), LocalDate.parse("2026-01-15"),
                PaymentMethods.CASH, null);
        var inst = installment(10L, 777L, 1L, 1, "2026-01-15");
        when(installmentRepository.findAllByIds(command.installmentIds())).thenReturn(List.of(inst));
        when(creditSaleQueryService.handle(any(GetCreditSaleByIdQuery.class))).thenReturn(Optional.of(sale));
        given(paymentRepository.save(any(Payment.class))).willAnswer(invocation -> invocation.getArgument(0));
        when(installmentRepository.existsAnyUnpaidByCreditSaleId(777L)).thenReturn(true);

        var result = service.handle(command);

        assertThat(result.isSuccess()).isTrue();
        verify(externalCreditService, never()).markCreditSaleAsPaidOnTime(anyLong());
        verify(externalCreditService, never()).markCreditSaleAsPaidLate(anyLong());
    }

    @Test
    void marksTheSalePaidLateWhenAtLeastOneInstallmentWasPaidLate() {
        var command = new RegisterPaymentCommand(1L, List.of(10L), LocalDate.parse("2026-01-15"),
                PaymentMethods.CASH, null);
        var inst = installment(10L, 777L, 1L, 1, "2026-01-15");
        when(installmentRepository.findAllByIds(command.installmentIds())).thenReturn(List.of(inst));
        when(creditSaleQueryService.handle(any(GetCreditSaleByIdQuery.class))).thenReturn(Optional.of(sale));
        given(paymentRepository.save(any(Payment.class))).willAnswer(invocation -> invocation.getArgument(0));
        when(installmentRepository.existsAnyUnpaidByCreditSaleId(777L)).thenReturn(false);
        when(installmentRepository.existsAnyPaidLateByCreditSaleId(777L)).thenReturn(true);

        var result = service.handle(command);

        assertThat(result.isSuccess()).isTrue();
        verify(externalCreditService).markCreditSaleAsPaidLate(777L);
        verify(externalCreditService, never()).markCreditSaleAsPaidOnTime(anyLong());
    }

    @Test
    void rollsBackAndReturnsUnexpectedErrorWhenPersistenceFails() {
        var command = new RegisterPaymentCommand(1L, List.of(10L), LocalDate.parse("2026-01-15"),
                PaymentMethods.CASH, null);
        when(installmentRepository.findAllByIds(command.installmentIds()))
                .thenReturn(List.of(installment(10L, 777L, 1L, 1, "2026-01-15")));
        when(creditSaleQueryService.handle(any(GetCreditSaleByIdQuery.class))).thenReturn(Optional.of(sale));
        given(paymentRepository.save(any(Payment.class))).willThrow(new RuntimeException("db down"));

        var status = Mockito.mock(TransactionStatus.class);
        try (MockedStatic<TransactionAspectSupport> txs = Mockito.mockStatic(TransactionAspectSupport.class)) {
            txs.when(TransactionAspectSupport::currentTransactionStatus).thenReturn(status);

            var result = service.handle(command);

            assertThat(result.isFailure()).isTrue();
            assertThat(errorOf(result).code()).isEqualTo("UNEXPECTED_ERROR");
            verify(status).setRollbackOnly();
        }
    }

    private static ApplicationError errorOf(Result<Payment, ApplicationError> result) {
        return ((Result.Failure<Payment, ApplicationError>) result).error();
    }

    private static Payment valueOf(Result<Payment, ApplicationError> result) {
        return ((Result.Success<Payment, ApplicationError>) result).value();
    }

    private Installment installment(Long id, Long saleId, Long profileId, int number, String dueDate) {
        var i = new Installment(saleId, profileId, number, LocalDate.parse(dueDate),
                new BigDecimal("80.00"),
                new BigDecimal("20.00"),
                new BigDecimal("100.00"),
                new BigDecimal("0.00"));
        i.setId(id);
        return i;
    }
}
