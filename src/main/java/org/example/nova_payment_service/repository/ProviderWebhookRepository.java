package org.example.nova_payment_service.repository;

import org.example.nova_payment_service.entity.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;

public interface ProviderWebhookRepository extends JpaRepository<PaymentTransaction, UUID> {

    Optional<PaymentTransaction> findFirstByOrderIdOrderByCreatedAtDesc(UUID orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT transaction FROM PaymentTransaction transaction WHERE transaction.id = :id")
    Optional<PaymentTransaction> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = """
            SELECT id
            FROM transactions
            WHERE status = 'completed'
              AND seller_balance_settled_at IS NULL
              AND checkout_request_hash IS NOT NULL
            ORDER BY updated_at
            LIMIT 100
            """, nativeQuery = true)
    List<UUID> findCompletedTransactionsPendingSellerSettlement();

    @Query(value = """
            SELECT id
            FROM transactions
            WHERE checkout_request_hash IS NOT NULL
              AND order_callback_delivered_status IS DISTINCT FROM status
            ORDER BY updated_at
            LIMIT 100
            """, nativeQuery = true)
    List<UUID> findIdsWithPendingOrderCallback();

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE transactions
            SET order_callback_delivered_status = CAST(:deliveredStatus AS transaction_status)
            WHERE id = :id
              AND status = CAST(:deliveredStatus AS transaction_status)
            """, nativeQuery = true)
    int markOrderCallbackDelivered(@Param("id") UUID id, @Param("deliveredStatus") String deliveredStatus);

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE transactions
            SET provider_reference = COALESCE(:providerReference, provider_reference),
                provider_notification_token_hash = COALESCE(:notificationTokenHash, provider_notification_token_hash),
                provider_action_url = COALESCE(:actionUrl, provider_action_url),
                failure_reason = :failureReason,
                status = CASE
                    WHEN status = 'pending' THEN CAST(:status AS transaction_status)
                    ELSE status
                END
            WHERE id = :id
            """, nativeQuery = true)
    int recordCheckoutProviderResult(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("providerReference") String providerReference,
            @Param("notificationTokenHash") String notificationTokenHash,
            @Param("actionUrl") String actionUrl,
            @Param("failureReason") String failureReason
    );

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE transactions
            SET status = CAST(:status AS transaction_status),
                provider_transaction_reference = :transactionReference,
                updated_at = NOW()
            WHERE method = 'mvola'
              AND provider_reference = :serverCorrelationId
              AND status = 'pending'
            """, nativeQuery = true)
    int completeMvolaPayment(
            @Param("status") String status,
            @Param("transactionReference") String transactionReference,
            @Param("serverCorrelationId") String serverCorrelationId
    );

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE transactions
            SET status = CAST(:status AS transaction_status),
                provider_transaction_reference = COALESCE(:transactionReference, provider_transaction_reference),
                updated_at = NOW()
            WHERE method = 'orange_money'
              AND provider_notification_token_hash = :notificationTokenHash
              AND status = 'pending'
            """, nativeQuery = true)
    int completeOrangeMoneyPayment(
            @Param("status") String status,
            @Param("transactionReference") String transactionReference,
            @Param("notificationTokenHash") String notificationTokenHash
    );

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE transactions
            SET status = CAST(:status AS transaction_status),
                provider_transaction_reference = :transactionReference,
                updated_at = NOW()
            WHERE method = 'card'
              AND provider_reference = :paymentIntentId
              AND status = 'pending'
            """, nativeQuery = true)
    int completeStripePayment(
            @Param("status") String status,
            @Param("transactionReference") String transactionReference,
            @Param("paymentIntentId") String paymentIntentId
    );

    @Query(value = """
            SELECT id, order_id AS "orderId", buyer_id AS "buyerId", method::text AS method, status::text AS status
            FROM transactions
            WHERE method = CAST(:method AS transaction_method)
              AND provider_reference = :providerReference
            """, nativeQuery = true)
    Optional<ProviderPaymentState> findStateByProviderReference(
            @Param("method") String method,
            @Param("providerReference") String providerReference
    );

    @Query(value = """
            SELECT id, order_id AS "orderId", buyer_id AS "buyerId", method::text AS method, status::text AS status
            FROM transactions
            WHERE method = 'orange_money'
              AND provider_notification_token_hash = :notificationTokenHash
            """, nativeQuery = true)
    Optional<ProviderPaymentState> findStateByNotificationTokenHash(
            @Param("notificationTokenHash") String notificationTokenHash
    );

    interface ProviderPaymentState {
        UUID getId();

        UUID getOrderId();

        UUID getBuyerId();

        String getMethod();

        String getStatus();
    }
}
