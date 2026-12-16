package org.example.nova_payment_service.service;

import org.example.nova_payment_service.dto.OrderPaymentStatusCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;

@Component
public class OrderStatusCallbackClient {
    private final RestClient restClient;
    private final String baseUrl;
    private final String internalServiceToken;

    public OrderStatusCallbackClient(
            RestClient.Builder builder,
            @Value("${payments.order-callback.base-url:}") String baseUrl,
            @Value("${internal.service-token:}") String internalServiceToken
    ) {
        this.restClient = builder.clone().build();
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.internalServiceToken = internalServiceToken == null ? "" : internalServiceToken;
    }

    public boolean isConfigured() {
        if (baseUrl.isBlank() || internalServiceToken.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(callbackUrl());
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public void send(OrderPaymentStatusCallback callback) {
        restClient.post()
                .uri(URI.create(callbackUrl()))
                .header("X-Internal-Service-Token", internalServiceToken)
                .body(callback)
                .retrieve()
                .toBodilessEntity();
    }

    private String callbackUrl() {
        return baseUrl.replaceAll("/+$", "") + "/internal/payments/status";
    }
}
