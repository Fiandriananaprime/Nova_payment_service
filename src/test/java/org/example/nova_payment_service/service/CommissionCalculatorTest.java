package org.example.nova_payment_service.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommissionCalculatorTest {
    @Test
    void calculatesMarketplaceCommissionToFourDecimalPlaces() {
        assertEquals(
                new BigDecimal("123.4560"),
                CommissionCalculator.calculate(new BigDecimal("1234.56"), new BigDecimal("10"))
        );
    }

    @Test
    void rejectsRatesOutsideTheConfiguredPercentageRange() {
        assertThrows(IllegalArgumentException.class, () ->
                CommissionCalculator.calculate(new BigDecimal("100"), new BigDecimal("100.01")));
    }

    @Test
    void creditsFutureEarningsAgainstSellerDebtBeforeMakingThemWithdrawable() {
        assertEquals(
                new SellerBalanceAllocation(new BigDecimal("25"), BigDecimal.ZERO),
                SellerBalanceAllocation.credit(
                        BigDecimal.ZERO,
                        new BigDecimal("75"),
                        new BigDecimal("100")
                )
        );
    }

    @Test
    void recordsUncoveredRefundAsSellerDebt() {
        assertEquals(
                new SellerBalanceAllocation(BigDecimal.ZERO, new BigDecimal("45")),
                SellerBalanceAllocation.refund(
                        new BigDecimal("40"),
                        new BigDecimal("5"),
                        new BigDecimal("80")
                )
        );
    }
}
