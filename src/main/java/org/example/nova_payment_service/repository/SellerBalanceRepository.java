package org.example.nova_payment_service.repository;

import jakarta.persistence.LockModeType;
import org.example.nova_payment_service.entity.SellerBalance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SellerBalanceRepository extends JpaRepository<SellerBalance, UUID> {
    Optional<SellerBalance> findBySellerId(UUID sellerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT balance FROM SellerBalance balance WHERE balance.sellerId = :sellerId")
    Optional<SellerBalance> findBySellerIdForUpdate(@Param("sellerId") UUID sellerId);
}
