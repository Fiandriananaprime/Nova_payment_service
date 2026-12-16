package org.example.nova_payment_service.service;

import org.example.nova_payment_service.dto.PaymentTransactionMethod;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.dto.RefundStatus;
import org.example.nova_payment_service.entity.PaymentMethod;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.entity.Refund;
import org.example.nova_payment_service.provider.MvolaPayoutProvider;
import org.example.nova_payment_service.provider.OrangeMoneyPayoutProvider;
import org.example.nova_payment_service.provider.PayoutProvider;
import org.example.nova_payment_service.provider.StripeProvider;
import org.example.nova_payment_service.repository.PaymentRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.repository.RefundRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RefundServiceTest {
    @Test
    void completesMobileRefundAndDebitsSellerShare() {
        UUID transactionId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        PaymentTransaction transaction = PaymentTransaction.builder()
                .id(transactionId)
                .buyerId(buyerId)
                .sellerId(sellerId)
                .amount(new BigDecimal("1000"))
                .commission(new BigDecimal("100"))
                .method(PaymentTransactionMethod.mvola)
                .status(PaymentTransactionStatus.completed)
                .paymentMethodId(paymentMethodId)
                .sellerBalanceSettledAt(Instant.now())
                .build();
        PaymentMethod paymentMethod = PaymentMethod.builder()
                .id(paymentMethodId)
                .userId(buyerId)
                .phone("0340000000")
                .verified(true)
                .build();

        ProviderWebhookRepository transactions = mock(ProviderWebhookRepository.class);
        RefundRepository refunds = mock(RefundRepository.class);
        PaymentRepository paymentMethods = mock(PaymentRepository.class);
        MvolaPayoutProvider mvola = mock(MvolaPayoutProvider.class);
        SellerBalanceService balances = mock(SellerBalanceService.class);
        OrderStatusCallbackService callbacks = mock(OrderStatusCallbackService.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        AtomicReference<Refund> storedRefund = new AtomicReference<>();

        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        when(transactions.findByIdForUpdate(transactionId)).thenReturn(Optional.of(transaction));
        when(refunds.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(refunds.findFirstByTransactionIdAndStatusOrderByCreatedAtDesc(transactionId, RefundStatus.requested))
                .thenReturn(Optional.empty());
        when(refunds.sumByTransactionIdAndStatus(transactionId, RefundStatus.processed))
                .thenReturn(BigDecimal.ZERO);
        when(paymentMethods.findByIdAndUserId(paymentMethodId, buyerId)).thenReturn(Optional.of(paymentMethod));
        when(refunds.saveAndFlush(any(Refund.class))).thenAnswer(invocation -> {
            Refund refund = invocation.getArgument(0);
            storedRefund.set(refund);
            return refund;
        });
        when(refunds.findById(any(UUID.class))).thenAnswer(invocation ->
                Optional.ofNullable(storedRefund.get()));
        when(refunds.findByIdForUpdate(any(UUID.class))).thenAnswer(invocation ->
                Optional.ofNullable(storedRefund.get()));
        when(mvola.execute(
                eq(new BigDecimal("1000")),
                eq(paymentMethod.getPhone()),
                anyString(),
                eq("refund:refund-key"),
                any(UUID.class)
        )).thenReturn(new PayoutProvider.PayoutResult("COMPLETED", "provider-refund-1", null));

        RefundService service = new RefundService(
                transactions,
                refunds,
                paymentMethods,
                mock(StripeProvider.class),
                mvola,
                mock(OrangeMoneyPayoutProvider.class),
                mock(PaymentSettlementService.class),
                balances,
                callbacks,
                transactionManager
        );

        var response = service.requestFullRefund(transactionId, "refund-key", "Order cancelled");

        assertEquals(RefundStatus.processed, response.status());
        assertEquals(new BigDecimal("1000"), response.amount());
        verify(balances).debitRefund(
                storedRefund.get().getId(),
                transactionId,
                sellerId,
                new BigDecimal("900"),
                new BigDecimal("100")
        );
        verify(callbacks).deliverPendingStatus(transactionId);
    }

    @Test
    void rejectsRefundForNonAdministratorBeforeCallingRefundService() {
        RefundService refundService = mock(RefundService.class);
        AdminPaymentService service = new AdminPaymentService(mock(
                org.example.nova_payment_service.repository.PaymentTransactionRepository.class
        ), refundService);

        org.springframework.web.server.ResponseStatusException exception =
                org.junit.jupiter.api.Assertions.assertThrows(
                        org.springframework.web.server.ResponseStatusException.class,
                        () -> service.refund("buyer", UUID.randomUUID(), "key", null)
                );

        assertEquals(403, exception.getStatusCode().value());
        verifyNoInteractions(refundService);
    }
}
