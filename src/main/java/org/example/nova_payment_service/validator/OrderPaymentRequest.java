package org.example.nova_payment_service.validator;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.example.nova_payment_service.dto.PaymentTransactionMethod;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderPaymentRequest(
        @NotNull UUID buyerId,
        @NotNull UUID sellerId,
        @NotNull
        @DecimalMin(value = "0.0001")
        @Digits(integer = 15, fraction = 4)
        BigDecimal amount,
        @NotNull PaymentTransactionMethod paymentMethod,
        @NotNull UUID paymentMethodId,
        @Size(max = 30) String paymentPhoneNumber,
        @jakarta.validation.constraints.NotBlank
        @Size(max = 255) String idempotencyKey
) {
}
