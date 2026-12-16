package org.example.nova_payment_service.service;

import java.math.BigDecimal;

public record SellerBalanceAllocation(BigDecimal available, BigDecimal debt) {
    public static SellerBalanceAllocation credit(
            BigDecimal available,
            BigDecimal debt,
            BigDecimal earnings
    ) {
        BigDecimal debtPayment = earnings.min(debt);
        return new SellerBalanceAllocation(
                available.add(earnings.subtract(debtPayment)),
                debt.subtract(debtPayment)
        );
    }

    public static SellerBalanceAllocation refund(
            BigDecimal available,
            BigDecimal debt,
            BigDecimal sellerShare
    ) {
        BigDecimal availableReduction = available.min(sellerShare);
        return new SellerBalanceAllocation(
                available.subtract(availableReduction),
                debt.add(sellerShare.subtract(availableReduction))
        );
    }
}
