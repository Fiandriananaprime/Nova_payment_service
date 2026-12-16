package org.example.nova_payment_service.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class CommissionCalculator {
    private CommissionCalculator() {}

    public static BigDecimal calculate(BigDecimal amount, BigDecimal ratePercent) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (ratePercent == null || ratePercent.compareTo(BigDecimal.ZERO) < 0
                || ratePercent.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("commission rate must be between 0 and 100");
        }
        return amount.multiply(ratePercent).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
    }
}
