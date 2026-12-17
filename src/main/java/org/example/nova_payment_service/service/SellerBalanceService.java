package org.example.nova_payment_service.service;

import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.entity.SellerBalance;
import org.example.nova_payment_service.entity.SellerBalanceHistory;
import org.example.nova_payment_service.exception.BalanceException;
import org.example.nova_payment_service.exception.BalanceNotFound;

import org.example.nova_payment_service.repository.SellerBalanceHistoryRepository;
import org.example.nova_payment_service.repository.SellerBalanceRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SellerBalanceService {
    private final SellerBalanceRepository repository;
    private final SellerBalanceHistoryRepository historyRepository;
    private final JdbcTemplate jdbc;

    public SellerBalance createSellerBalance(UUID sellerId) {
        return repository.findBySellerId(sellerId)
                .orElseGet(() -> repository.save(new SellerBalance(sellerId)));
    }

    @Transactional
    public void creditSale(UUID transactionId, UUID sellerId, BigDecimal amount, BigDecimal commission) {
        BigDecimal sellerEarnings = amount.subtract(commission);
        ensureBalanceExists(sellerId);
        BalanceAmounts current = lockBalance(sellerId);
        int inserted = jdbc.update("""
                INSERT INTO seller_balance_ledger (seller_id, source_type, source_id, amount, commission)
                VALUES (?, 'sale', ?, ?, ?)
                ON CONFLICT (source_type, source_id) DO NOTHING
                """, sellerId, transactionId, sellerEarnings, commission);
        if (inserted == 0) return;

        SellerBalanceAllocation allocation = SellerBalanceAllocation.credit(
                current.available(),
                current.debt(),
                sellerEarnings
        );
        jdbc.update("""
                UPDATE seller_balances
                SET available_amount = ?, debt_amount = ?
                WHERE seller_id = ?
                """, allocation.available(), allocation.debt(), sellerId);
    }

    @Transactional
    public void debitRefund(
            UUID refundId,
            UUID transactionId,
            UUID sellerId,
            BigDecimal sellerShare,
            BigDecimal commission
    ) {
        ensureBalanceExists(sellerId);
        BalanceAmounts current = lockBalance(sellerId);
        Long saleCount = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM seller_balance_ledger
                WHERE source_type = 'sale' AND source_id = ?
                """, Long.class, transactionId);
        boolean sellerWasCredited = saleCount != null && saleCount > 0;
        BigDecimal debitAmount = sellerWasCredited ? sellerShare : BigDecimal.ZERO;
        BigDecimal reversedCommission = sellerWasCredited ? commission.negate() : BigDecimal.ZERO;
        int inserted = jdbc.update("""
                INSERT INTO seller_balance_ledger (seller_id, source_type, source_id, amount, commission)
                VALUES (?, 'refund', ?, ?, ?)
                ON CONFLICT (source_type, source_id) DO NOTHING
                """, sellerId, refundId, debitAmount.negate(), reversedCommission);
        if (inserted == 0 || !sellerWasCredited) return;

        SellerBalanceAllocation allocation = SellerBalanceAllocation.refund(
                current.available(),
                current.debt(),
                debitAmount
        );
        jdbc.update("""
                UPDATE seller_balances
                SET available_amount = ?, debt_amount = ?
                WHERE seller_id = ?
                """, allocation.available(), allocation.debt(), sellerId);
    }

    @Transactional
    public SellerBalance initiatePayout(BigDecimal amount, UUID sellerId) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BalanceException("Amount must be positive");
        }

        SellerBalance sb = repository.findBySellerIdForUpdate(sellerId)
                .orElseThrow(() -> new BalanceNotFound("User " + sellerId + " not found"));

        if (sb.getAvailableAmount().compareTo(amount) < 0) {
            throw new BalanceException("Balance not enough");
        }

        sb.setAvailableAmount(sb.getAvailableAmount().subtract(amount));
        sb.setReservedAmount(sb.getReservedAmount().add(amount));

        return repository.save(sb);
    }

    @Transactional
    public SellerBalance confirmPayout(UUID sellerId, UUID payoutId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BalanceException("Amount must be positive");
        }
        SellerBalance sb = repository.findBySellerIdForUpdate(sellerId)
                .orElseThrow(() -> new BalanceNotFound("User " + sellerId + " not found"));

        if (sb.getReservedAmount().compareTo(amount) < 0) {
            throw new BalanceException("Reserved balance not enough");
        }

        sb.setReservedAmount(sb.getReservedAmount().subtract(amount));

        historyRepository.save(SellerBalanceHistory.builder()
                .sellerId(sellerId)
                .balance(sb.getAvailableAmount())
                .currency("MGA")
                .payoutId(payoutId)
                .recordedAt(Instant.now())
                .build());

        return repository.save(sb);
    }

    @Transactional
    public SellerBalance releasePayout(UUID sellerId, UUID payoutId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BalanceException("Amount must be positive");
        }
        SellerBalance sb = repository.findBySellerIdForUpdate(sellerId)
                .orElseThrow(() -> new BalanceNotFound("User " + sellerId + " not found"));

        if (sb.getReservedAmount().compareTo(amount) < 0) {
            throw new BalanceException("Reserved balance not enough to release payout");
        }

        sb.setReservedAmount(sb.getReservedAmount().subtract(amount));
        sb.setAvailableAmount(sb.getAvailableAmount().add(amount));

        SellerBalance saved = repository.save(sb);
        historyRepository.save(SellerBalanceHistory.builder()
                .sellerId(sellerId)
                .balance(saved.getAvailableAmount())
                .currency(saved.getCurrency())
                .payoutId(payoutId)
                .recordedAt(Instant.now())
                .build());
        return saved;
    }

    @Transactional
    public void recordPayoutBalance(UUID sellerId, UUID payoutId, BigDecimal balance) {
        historyRepository.save(SellerBalanceHistory.builder()
                .sellerId(sellerId)
                .balance(balance)
                .currency("MGA")
                .payoutId(payoutId)
                .recordedAt(Instant.now())
                .build());
    }

    private void ensureBalanceExists(UUID sellerId) {
        jdbc.update("""
                INSERT INTO seller_balances (seller_id)
                VALUES (?)
                ON CONFLICT (seller_id) DO NOTHING
                """, sellerId);
    }

    private BalanceAmounts lockBalance(UUID sellerId) {
        return jdbc.queryForObject("""
                SELECT available_amount, debt_amount
                FROM seller_balances
                WHERE seller_id = ?
                FOR UPDATE
                """, (resultSet, rowNumber) -> new BalanceAmounts(
                resultSet.getBigDecimal("available_amount"),
                resultSet.getBigDecimal("debt_amount")
        ), sellerId);
    }

    private record BalanceAmounts(BigDecimal available, BigDecimal debt) {}
}
