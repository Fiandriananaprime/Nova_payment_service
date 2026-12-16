package org.example.nova_payment_service.service;

import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.dto.OrderPaymentStatusCallback;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
@RequiredArgsConstructor
public class OrderStatusCallbackService {
    private static final Logger logger = LoggerFactory.getLogger(OrderStatusCallbackService.class);

    private final ProviderWebhookRepository repository;
    private final OrderStatusCallbackClient callbackClient;

    public void validateConfiguration() {
        if (!callbackClient.isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Order status callback URL and internal service token must be configured."
            );
        }
    }

    public void deliverPendingStatus(UUID transactionId) {
        if (!callbackClient.isConfigured()) {
            return;
        }
        PaymentTransaction transaction = repository.findById(transactionId).orElse(null);
        if (transaction == null
                || transaction.getCheckoutRequestHash() == null
                || transaction.getOrderCallbackDeliveredStatus() == transaction.getStatus()) {
            return;
        }

        OrderPaymentStatusCallback callback = new OrderPaymentStatusCallback(
                transaction.getOrderId(),
                transaction.getBuyerId(),
                transaction.getStatus().name(),
                transaction.getId(),
                "orange_money".equals(transaction.getMethod().name()) ? null : transaction.getProviderReference()
        );
        try {
            callbackClient.send(callback);
            repository.markOrderCallbackDelivered(transactionId, transaction.getStatus().name());
        } catch (RestClientException exception) {
            logger.warn("Order status callback failed for transaction {} ({})",
                    transactionId, exception.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${payments.order-callback.retry-delay-ms:5000}")
    public void retryPendingCallbacks() {
        if (!callbackClient.isConfigured()) {
            return;
        }
        repository.findIdsWithPendingOrderCallback().forEach(this::deliverPendingStatus);
    }
}
