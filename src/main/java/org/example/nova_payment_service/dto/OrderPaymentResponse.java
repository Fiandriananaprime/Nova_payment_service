package org.example.nova_payment_service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderPaymentResponse(
        String status,
        UUID transactionId,
        String providerReference,
        String actionUrl,
        String clientSecret
) {
}
