package org.example.nova_payment_service.repository;

import jakarta.persistence.LockModeType;
import org.example.nova_payment_service.dto.RefundStatus;
import org.example.nova_payment_service.entity.Refund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID> {
    Optional<Refund> findByIdempotencyKey(String idempotencyKey);

    Optional<Refund> findFirstByTransactionIdAndStatusOrderByCreatedAtDesc(
            UUID transactionId,
            RefundStatus status
    );

    @Query("""
            SELECT COALESCE(SUM(refund.amount), 0)
            FROM Refund refund
            WHERE refund.transactionId = :transactionId
              AND refund.status = :status
            """)
    BigDecimal sumByTransactionIdAndStatus(
            @Param("transactionId") UUID transactionId,
            @Param("status") RefundStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT refund FROM Refund refund WHERE refund.id = :id")
    Optional<Refund> findByIdForUpdate(@Param("id") UUID id);
}
