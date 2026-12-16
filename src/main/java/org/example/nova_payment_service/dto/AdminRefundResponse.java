package org.example.nova_payment_service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdminRefundResponse(
        UUID id,
        UUID transactionId,
        BigDecimal amount,
        RefundStatus status,
        String providerReference,
        String failureReason,
        Instant createdAt,
        Instant processedAt
) {
}
