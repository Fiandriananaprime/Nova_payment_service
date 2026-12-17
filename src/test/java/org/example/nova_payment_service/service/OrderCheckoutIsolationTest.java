package org.example.nova_payment_service.service;

import org.example.nova_payment_service.client.PlatformCommissionClient;
import org.example.nova_payment_service.dto.OrderPaymentResponse;
import org.example.nova_payment_service.dto.PaymentTransactionMethod;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.provider.MvolaProviderClient;
import org.example.nova_payment_service.provider.OrangeMoneyProviderClient;
import org.example.nova_payment_service.provider.StripeProvider;
import org.example.nova_payment_service.repository.PaymentRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.validator.OrderPaymentRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderCheckoutIsolationTest {
    private final PaymentRepository paymentMethods = mock(PaymentRepository.class);
    private final ProviderWebhookRepository transactions = mock(ProviderWebhookRepository.class);
    private final CheckoutReservationService reservationService = mock(CheckoutReservationService.class);
    private final PaymentSettlementService settlement = mock(PaymentSettlementService.class);
    private final OrderStatusCallbackService callbacks = mock(OrderStatusCallbackService.class);
    private final OrderCheckoutService service = new OrderCheckoutService(
            paymentMethods, transactions, reservationService,
            mock(MvolaProviderClient.class), mock(OrangeMoneyProviderClient.class),
            mock(StripeProvider.class), mock(PlatformCommissionClient.class), settlement, callbacks);

    private OrderPaymentRequest request(UUID buyerId, UUID sellerId, UUID methodId, String amount) {
        return new OrderPaymentRequest(buyerId, sellerId, new BigDecimal(amount),
                PaymentTransactionMethod.mvola, methodId, null, "order-key");
    }

    private PaymentTransaction transaction(UUID orderId, OrderPaymentRequest request, String hash) {
        return PaymentTransaction.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .buyerId(request.buyerId())
                .sellerId(request.sellerId())
                .amount(request.amount())
                .method(PaymentTransactionMethod.mvola)
                .commission(new BigDecimal("10"))
                .status(PaymentTransactionStatus.pending)
                .paymentMethodId(request.paymentMethodId())
                .checkoutRequestHash(hash)
                .providerReference("provider-ref")
                .build();
    }

    private static String hash(OrderPaymentRequest request) throws Exception {
        String payload = String.join("\n",
                request.buyerId().toString(),
                request.sellerId().toString(),
                request.amount().stripTrailingZeros().toPlainString(),
                request.paymentMethod().name(),
                request.paymentMethodId().toString()
        );
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(payload.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void mismatchedRetryIsRejectedBeforeSettlementOrCallbackSideEffects() throws Exception {
        UUID orderId = UUID.randomUUID();
        OrderPaymentRequest original = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "1000");
        PaymentTransaction existing = transaction(orderId, original, hash(original));
        when(transactions.findFirstByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(Optional.of(existing));
        OrderPaymentRequest changed = request(original.buyerId(), original.sellerId(), original.paymentMethodId(), "2000");

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.initiate(orderId, changed));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(settlement, never()).settleCompletedTransaction(any());
        verify(callbacks, never()).deliverPendingStatus(any());
        verify(reservationService, never()).reserve(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void matchingRetrySettlesAndDeliversExistingStatusWithoutCreatingANewCharge() throws Exception {
        UUID orderId = UUID.randomUUID();
        OrderPaymentRequest request = request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "1000");
        PaymentTransaction existing = transaction(orderId, request, hash(request));
        when(transactions.findFirstByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(Optional.of(existing));

        OrderPaymentResponse response = service.initiate(orderId, request);

        assertEquals(existing.getId(), response.transactionId());
        assertEquals("pending", response.status());
        verify(settlement).settleCompletedTransaction(existing.getId());
        verify(callbacks).deliverPendingStatus(existing.getId());
        verify(reservationService, never()).reserve(any(), any(), any(), any(), any(), any(), any(), any());
    }
}
