package org.example.nova_payment_service.dto;

import jakarta.validation.constraints.Size;

public record AdminRefundRequest(
        @Size(max = 500) String reason
) {
}
