package org.example.nova_payment_service.service;

import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentSettlementService {
    private final ProviderWebhookRepository transactions;
    private final SellerBalanceService balances;

    @Transactional
    public boolean settleCompletedTransaction(UUID transactionId) {
        PaymentTransaction transaction = transactions.findByIdForUpdate(transactionId)
                .orElseThrow(() -> new IllegalStateException("Payment transaction not found"));
        if (transaction.getStatus() != PaymentTransactionStatus.completed
                || transaction.getCheckoutRequestHash() == null
                || transaction.getSellerBalanceSettledAt() != null) {
            return false;
        }

        balances.creditSale(
                transaction.getId(),
                transaction.getSellerId(),
                transaction.getAmount(),
                transaction.getCommission()
        );
        transaction.setSellerBalanceSettledAt(Instant.now());
        return true;
    }

    @Scheduled(fixedDelayString = "${payments.seller-balance.settlement-retry-ms:5000}")
    public void retryCompletedSettlements() {
        transactions.findCompletedTransactionsPendingSellerSettlement()
                .forEach(this::settleCompletedTransaction);
    }
}
