package org.example.nova_payment_service.service;

import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.dto.PaymentTransactionMethod;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CheckoutReservationService {
    private final ProviderWebhookRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Reservation reserve(
            UUID orderId,
            UUID buyerId,
            UUID sellerId,
            BigDecimal amount,
            BigDecimal commission,
            PaymentTransactionMethod method,
            UUID paymentMethodId,
            String requestHash
    ) {
        var existing = repository.findFirstByOrderIdOrderByCreatedAtDesc(orderId);
        if (existing.isPresent()) {
            return new Reservation(existing.get(), false);
        }

        Instant now = Instant.now();
        PaymentTransaction transaction = PaymentTransaction.builder()
                .id(UUID.randomUUID())
                .orderId(orderId)
                .buyerId(buyerId)
                .sellerId(sellerId)
                .amount(amount)
                .method(method)
                .commission(commission)
                .status(PaymentTransactionStatus.pending)
                .paymentMethodId(paymentMethodId)
                .checkoutRequestHash(requestHash)
                .createdAt(now)
                .updatedAt(now)
                .build();

        return new Reservation(repository.saveAndFlush(transaction), true);
    }

    public record Reservation(PaymentTransaction transaction, boolean created) {
    }
}
