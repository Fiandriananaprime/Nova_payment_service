package org.example.nova_payment_service.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

@Component
public class PlatformCommissionClient {
    private final RestClient restClient;
    private final String adminServiceUrl;
    private final String internalServiceToken;

    public PlatformCommissionClient(
            RestClient.Builder builder,
            @Value("${admin.service.url:}") String adminServiceUrl,
            @Value("${internal.service.token:}") String internalServiceToken
    ) {
        this.restClient = builder.clone().build();
        this.adminServiceUrl = trimTrailingSlash(adminServiceUrl);
        this.internalServiceToken = internalServiceToken == null ? "" : internalServiceToken;
    }

    public BigDecimal getCommissionRate() {
        if (adminServiceUrl.isBlank() || internalServiceToken.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Admin service URL and internal service token must be configured."
            );
        }

        CommissionResponse response;
        try {
            response = restClient.get()
                    .uri(adminServiceUrl + "/internal/platform-settings/commission")
                    .header("Authorization", "Bearer " + internalServiceToken)
                    .retrieve()
                    .body(CommissionResponse.class);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Marketplace commission settings are unavailable.",
                    exception
            );
        }

        if (response == null || response.commissionRate() == null
                || response.commissionRate().compareTo(BigDecimal.ZERO) < 0
                || response.commissionRate().compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Admin service returned an invalid marketplace commission rate."
            );
        }
        return response.commissionRate();
    }

    private static String trimTrailingSlash(String value) {
        if (value == null) return "";
        String normalized = value.trim();
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        return normalized;
    }

    private record CommissionResponse(BigDecimal commissionRate) {}
}
