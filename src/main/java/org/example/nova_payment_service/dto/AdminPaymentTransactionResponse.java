package org.example.nova_payment_service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdminPaymentTransactionResponse(
        UUID id,
        UUID orderId,
        UUID buyerId,
        UUID sellerId,
        BigDecimal amount,
        BigDecimal commission,
        PaymentTransactionMethod method,
        PaymentTransactionStatus status,
        String providerTransactionReference,
        String failureReason,
        Instant createdAt,
        Instant updatedAt
) {
}
