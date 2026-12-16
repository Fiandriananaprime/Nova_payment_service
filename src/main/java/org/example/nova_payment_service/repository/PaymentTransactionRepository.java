package org.example.nova_payment_service.repository;

import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {
    Page<PaymentTransaction> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("""
            SELECT t.status AS status,
                   COUNT(t) AS transactionCount,
                   COALESCE(SUM(t.amount), 0) AS amount,
                   COALESCE(SUM(t.commission), 0) AS commission
            FROM PaymentTransaction t
            GROUP BY t.status
            """)
    List<AdminTransactionStatusSummary> summarizeByStatus();

    interface AdminTransactionStatusSummary {
        PaymentTransactionStatus getStatus();
        long getTransactionCount();
        BigDecimal getAmount();
        BigDecimal getCommission();
    }
}
