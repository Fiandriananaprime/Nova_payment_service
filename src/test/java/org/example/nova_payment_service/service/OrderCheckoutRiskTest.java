package org.example.nova_payment_service.service;

import org.example.nova_payment_service.client.PlatformCommissionClient;
import org.example.nova_payment_service.dto.OrderPaymentResponse;
import org.example.nova_payment_service.dto.PaymentMethodType;
import org.example.nova_payment_service.dto.PaymentTransactionMethod;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentMethod;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.provider.MvolaProviderClient;
import org.example.nova_payment_service.provider.OrangeMoneyProviderClient;
import org.example.nova_payment_service.provider.StripeProvider;
import org.example.nova_payment_service.repository.PaymentRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.validator.OrderPaymentRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderCheckoutRiskTest {
    private final PaymentRepository paymentMethods = mock(PaymentRepository.class);
    private final ProviderWebhookRepository transactions = mock(ProviderWebhookRepository.class);
    private final CheckoutReservationService reservationService = mock(CheckoutReservationService.class);
    private final MvolaProviderClient mvola = mock(MvolaProviderClient.class);
    private final OrangeMoneyProviderClient orange = mock(OrangeMoneyProviderClient.class);
    private final StripeProvider stripe = mock(StripeProvider.class);
    private final PlatformCommissionClient commissionClient = mock(PlatformCommissionClient.class);
    private final PaymentSettlementService settlement = mock(PaymentSettlementService.class);
    private final OrderStatusCallbackService callbacks = mock(OrderStatusCallbackService.class);
    private final OrderCheckoutService service = new OrderCheckoutService(
            paymentMethods, transactions, reservationService, mvola, orange, stripe,
            commissionClient, settlement, callbacks);

    private OrderPaymentRequest request(UUID buyerId, UUID sellerId, UUID methodId, String key) {
        return new OrderPaymentRequest(buyerId, sellerId, new BigDecimal("1000"),
                PaymentTransactionMethod.mvola, methodId, null, key);
    }

    private PaymentTransaction transaction(UUID orderId, UUID buyerId, UUID sellerId, UUID methodId,
                                           String hash, PaymentTransactionStatus status, String providerRef) {
        return PaymentTransaction.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .buyerId(buyerId)
                .sellerId(sellerId)
                .amount(new BigDecimal("1000"))
                .method(PaymentTransactionMethod.mvola)
                .commission(new BigDecimal("10"))
                .status(status)
                .paymentMethodId(methodId)
                .checkoutRequestHash(hash)
                .providerReference(providerRef)
                .build();
    }

    @Test
    void retryWithDifferentOrderPaymentPayloadIsRejectedWithoutNewCharge() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        UUID methodId = UUID.randomUUID();
        OrderPaymentRequest original = request(buyerId, sellerId, methodId, "key");
        PaymentTransaction existing = transaction(orderId, buyerId, sellerId, methodId,
                hash(original), PaymentTransactionStatus.pending, "provider-ref");
        OrderPaymentRequest changed = new OrderPaymentRequest(buyerId, sellerId, new BigDecimal("2000"),
                PaymentTransactionMethod.mvola, methodId, null, "key");
        when(transactions.findFirstByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(Optional.of(existing));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.initiate(orderId, changed));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(reservationService, never()).reserve(any(), any(), any(), any(), any(), any(), any(), anyString());
        verify(mvola, never()).initiatePayment(any());
    }

    @Test
    void providerInitiationExceptionLeavesPendingTransactionEligibleForSafeRetry() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        UUID methodId = UUID.randomUUID();
        OrderPaymentRequest request = request(buyerId, sellerId, methodId, "key");
        PaymentTransaction pending = transaction(orderId, buyerId, sellerId, methodId,
                hash(request), PaymentTransactionStatus.pending, null);
        PaymentMethod method = PaymentMethod.builder()
                .id(methodId).userId(buyerId).type(PaymentMethodType.mvola)
                .phone("0340000000").verified(true).build();
        when(transactions.findFirstByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(Optional.empty());
        when(reservationService.reserve(any(), any(), any(), any(), any(), any(), any(), anyString()))
                .thenReturn(new CheckoutReservationService.Reservation(pending, true));
        when(paymentMethods.findByIdAndUserId(methodId, buyerId)).thenReturn(Optional.of(method));
        when(commissionClient.getCommissionRate()).thenReturn(new BigDecimal("1"));
        org.mockito.Mockito.doThrow(new IllegalStateException("provider timeout"))
                .when(mvola).initiatePayment(any());
        ReflectionTestUtils.setField(service, "mvolaCallbackUrl", "https://example.test/callback");

        assertThrows(IllegalStateException.class, () -> service.initiate(orderId, request));
        verify(transactions).recordCheckoutProviderResult(eq(pending.getId()), eq("pending"),
                eq(null), eq(null), eq(null), eq("Provider initiation failed; retry required"));
        verify(callbacks, never()).deliverPendingStatus(any());

        pending.setFailureReason("Provider initiation failed; retry required");
        when(transactions.findFirstByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(Optional.of(pending));
        org.mockito.Mockito.doReturn(
                new MvolaProviderClient.InitiationResponse("pending", "corr-1", "polling", 200))
                .when(mvola).initiatePayment(any());
        when(transactions.recordCheckoutProviderResult(any(), anyString(), any(), any(), any(), any())).thenReturn(1);
        when(transactions.findById(pending.getId())).thenReturn(Optional.of(pending));

        OrderPaymentResponse response = service.initiate(orderId, request);

        assertEquals(pending.getId(), response.transactionId());
        assertEquals("pending", response.status());
        verify(reservationService, org.mockito.Mockito.times(1))
                .reserve(any(), any(), any(), any(), any(), any(), any(), anyString());
        verify(transactions).recordCheckoutProviderResult(eq(pending.getId()), eq("pending"),
                eq("corr-1"), eq(null), eq(null), eq(null));
        verify(callbacks).deliverPendingStatus(pending.getId());
    }

    @Test
    void explicitProviderRejectionCanBeRetriedWithoutCreatingANewTransaction() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        UUID methodId = UUID.randomUUID();
        OrderPaymentRequest request = request(buyerId, sellerId, methodId, "key");
        PaymentTransaction rejected = transaction(orderId, buyerId, sellerId, methodId,
                hash(request), PaymentTransactionStatus.failed, null);
        rejected.setFailureReason("Provider rejected payment initiation");
        PaymentMethod method = PaymentMethod.builder()
                .id(methodId).userId(buyerId).type(PaymentMethodType.mvola)
                .phone("0340000000").verified(true).build();
        when(transactions.findFirstByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(Optional.of(rejected));
        when(paymentMethods.findByIdAndUserId(methodId, buyerId)).thenReturn(Optional.of(method));
        when(commissionClient.getCommissionRate()).thenReturn(new BigDecimal("1"));
        org.mockito.Mockito.doReturn(
                new MvolaProviderClient.InitiationResponse("pending", "corr-2", "polling", 200))
                .when(mvola).initiatePayment(any());
        when(transactions.recordCheckoutProviderResult(any(), anyString(), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    rejected.setStatus(PaymentTransactionStatus.pending);
                    rejected.setProviderReference("corr-2");
                    rejected.setProviderActionUrl(null);
                    rejected.setFailureReason(null);
                    return 1;
                });
        when(transactions.findById(rejected.getId())).thenReturn(Optional.of(rejected));
        ReflectionTestUtils.setField(service, "mvolaCallbackUrl", "https://example.test/callback");

        OrderPaymentResponse response = service.initiate(orderId, request);

        assertEquals(rejected.getId(), response.transactionId());
        assertEquals("pending", response.status());
        verify(mvola).initiatePayment(any());
        verify(reservationService, never()).reserve(any(), any(), any(), any(), any(), any(), any(), anyString());
        verify(transactions).recordCheckoutProviderResult(eq(rejected.getId()), eq("pending"),
                eq("corr-2"), eq(null), eq(null), eq(null));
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
}
