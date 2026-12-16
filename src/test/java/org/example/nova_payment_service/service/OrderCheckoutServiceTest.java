package org.example.nova_payment_service.service;

import org.example.nova_payment_service.dto.OrderPaymentResponse;
import org.example.nova_payment_service.dto.PaymentTransactionMethod;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.client.PlatformCommissionClient;
import org.example.nova_payment_service.provider.MvolaProviderClient;
import org.example.nova_payment_service.provider.OrangeMoneyProviderClient;
import org.example.nova_payment_service.provider.StripeProvider;
import org.example.nova_payment_service.repository.PaymentRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.validator.OrderPaymentRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderCheckoutServiceTest {
    @Test
    void returnsExistingOrderPaymentWithoutInitiatingAnotherProviderCharge() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        OrderPaymentRequest request = new OrderPaymentRequest(
                buyerId,
                sellerId,
                new BigDecimal("1250"),
                PaymentTransactionMethod.mvola,
                paymentMethodId,
                null,
                "checkout-retry-key"
        );
        String requestHash = hash(request);
        UUID transactionId = UUID.randomUUID();
        PaymentTransaction transaction = PaymentTransaction.builder()
                .id(transactionId)
                .orderId(orderId)
                .buyerId(buyerId)
                .sellerId(sellerId)
                .amount(request.amount())
                .method(PaymentTransactionMethod.mvola)
                .commission(BigDecimal.ZERO)
                .status(PaymentTransactionStatus.pending)
                .paymentMethodId(paymentMethodId)
                .checkoutRequestHash(requestHash)
                .build();

        PaymentRepository paymentMethods = mock(PaymentRepository.class);
        ProviderWebhookRepository transactions = mock(ProviderWebhookRepository.class);
        CheckoutReservationService reservation = mock(CheckoutReservationService.class);
        MvolaProviderClient mvola = mock(MvolaProviderClient.class);
        OrangeMoneyProviderClient orange = mock(OrangeMoneyProviderClient.class);
        StripeProvider stripe = mock(StripeProvider.class);
        PlatformCommissionClient commissionClient = mock(PlatformCommissionClient.class);
        PaymentSettlementService settlementService = mock(PaymentSettlementService.class);
        OrderStatusCallbackService callbacks = mock(OrderStatusCallbackService.class);
        when(transactions.findFirstByOrderIdOrderByCreatedAtDesc(orderId)).thenReturn(Optional.of(transaction));

        OrderCheckoutService service = new OrderCheckoutService(
                paymentMethods, transactions, reservation, mvola, orange, stripe,
                commissionClient, settlementService, callbacks);

        OrderPaymentResponse response = service.initiate(orderId, request);

        assertEquals("pending", response.status());
        assertEquals(transactionId, response.transactionId());
        verify(callbacks).deliverPendingStatus(transactionId);
        verifyNoInteractions(paymentMethods, reservation, mvola, orange, stripe);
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
