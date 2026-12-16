package org.example.nova_payment_service.provider;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class MvolaProviderClient {
    private static final String API_PATH = "/mvola/mm/transactions/type/merchantpay/1.0.0";
    private static final String TOKEN_SCOPE = "EXT_INT_MVOLA_SCOPE";

    private final RestClient tokenClient;
    private final RestClient apiClient;
    private final String baseUrl;
    private final String clientKey;
    private final String clientSecret;
    private final String merchantMsisdn;
    private final String partnerName;
    private final String userLanguage;
    private final boolean production;
    private volatile CachedToken cachedToken;

    public MvolaProviderClient(RestClient.Builder builder, Environment environment) {
        this.production = environment.acceptsProfiles(Profiles.of("prod"))
                || "production".equalsIgnoreCase(environment.getProperty("NODE_ENV", ""));
        String configuredBaseUrl = environment.getProperty("MVOLA_BASE_URL", "").trim();
        this.baseUrl = configuredBaseUrl.isBlank()
                ? (production ? "" : "http://localhost:4010")
                : trimTrailingSlash(configuredBaseUrl);
        String clientBaseUrl = baseUrl.isBlank() ? "http://localhost:4010" : baseUrl;
        this.tokenClient = builder.clone().baseUrl(clientBaseUrl).build();
        this.apiClient = builder.clone().baseUrl(clientBaseUrl).build();
        this.clientKey = environment.getProperty("MVOLA_CLIENT_KEY", "").trim();
        this.clientSecret = environment.getProperty("MVOLA_CLIENT_SECRET", "").trim();
        this.merchantMsisdn = environment.getProperty("MVOLA_MERCHANT_MSISDN", "").trim();
        this.partnerName = environment.getProperty("MVOLA_PARTNER_NAME", "NovaMarket").trim();
        this.userLanguage = environment.getProperty("MVOLA_USER_LANGUAGE", "FR").trim().toUpperCase();
    }

    public InitiationResponse initiatePayment(PaymentRequest request) {
        validatePaymentRequest(request);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", request.amount().stripTrailingZeros().toPlainString());
        body.put("currency", "Ar");
        body.put("descriptionText", request.description().trim());
        body.put("requestingOrganisationTransactionReference", request.transactionReference().trim());
        body.put("originalTransactionReference", request.transactionReference().trim());
        body.put("requestDate", Instant.now().toString());
        body.put("debitParty", List.of(keyValue("msisdn", request.customerMsisdn().trim())));
        body.put("creditParty", List.of(keyValue("msisdn", merchantMsisdn)));

        List<Map<String, String>> metadata = new ArrayList<>();
        metadata.add(keyValue("partnerName", partnerName));
        if (request.metadata() != null) {
            request.metadata().stream()
                    .filter(item -> item != null && item.key() != null && item.value() != null)
                    .map(item -> keyValue(item.key(), item.value()))
                    .forEach(metadata::add);
        }
        body.put("metadata", metadata);

        try {
            RestClient.RequestBodySpec requestSpec = apiClient.post()
                    .uri(API_PATH + "/")
                    .headers(headers -> applyCommonHeaders(headers, accessToken()))
                    .contentType(MediaType.APPLICATION_JSON);
            String callbackUrl = blankToNull(request.callbackUrl());
            if (callbackUrl != null) requestSpec.header("X-Callback-URL", callbackUrl);

            Map<?, ?> response = requestSpec.body(body).retrieve().body(Map.class);
            if (response == null) throw new IllegalStateException("MVola returned an empty initiation response");
            return new InitiationResponse(
                    stringValue(response, "status"),
                    stringValue(response, "serverCorrelationId"),
                    stringValue(response, "notificationMethod"),
                    200
            );
        } catch (RestClientResponseException exception) {
            throw providerException(exception);
        }
    }

    public TransactionStatus getTransactionStatus(String serverCorrelationId) {
        requireText(serverCorrelationId, "serverCorrelationId");
        validateConfiguration();
        try {
            Map<?, ?> response = apiClient.get()
                    .uri(API_PATH + "/status/{id}", serverCorrelationId.trim())
                    .headers(headers -> applyCommonHeaders(headers, accessToken()))
                    .retrieve()
                    .body(Map.class);
            if (response == null) throw new IllegalStateException("MVola returned an empty transaction status");
            return new TransactionStatus(
                    stringValue(response, "status"),
                    stringValue(response, "serverCorrelationId"),
                    stringValue(response, "notificationMethod"),
                    stringValue(response, "objectReference"),
                    200
            );
        } catch (RestClientResponseException exception) {
            throw providerException(exception);
        }
    }

    public Map<String, Object> getTransactionDetails(String transactionReference) {
        requireText(transactionReference, "transactionReference");
        validateConfiguration();
        try {
            Map<?, ?> response = apiClient.get()
                    .uri(API_PATH + "/{id}", transactionReference.trim())
                    .headers(headers -> applyCommonHeaders(headers, accessToken()))
                    .retrieve()
                    .body(Map.class);
            if (response == null) throw new IllegalStateException("MVola returned an empty transaction details response");
            Map<String, Object> result = new LinkedHashMap<>();
            response.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (RestClientResponseException exception) {
            throw providerException(exception);
        }
    }

    private void applyCommonHeaders(HttpHeaders headers, String token) {
        headers.setBearerAuth(token);
        headers.set("Version", "1.0");
        headers.set("X-CorrelationID", UUID.randomUUID().toString());
        headers.set("UserLanguage", userLanguage);
        headers.set("UserAccountIdentifier", "msisdn;" + merchantMsisdn);
        headers.set("partnerName", partnerName);
        headers.setCacheControl("no-cache");
        headers.set("Accept-Charset", "utf-8");
    }

    private synchronized String accessToken() {
        CachedToken current = cachedToken;
        if (current != null && Instant.now().isBefore(current.expiresAt())) return current.value();

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("scope", TOKEN_SCOPE);
        String credentials = clientKey + ":" + clientSecret;
        String authorization = "Basic " + Base64.getEncoder()
                .encodeToString(credentials.getBytes(StandardCharsets.UTF_8));

        try {
            Map<?, ?> response = tokenClient.post()
                    .uri("/token")
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(Map.class);

            String token = response == null || response.get("access_token") == null
                    ? "" : String.valueOf(response.get("access_token"));
            long expiresIn = numberValue(response == null ? null : response.get("expires_in"), 3600L);
            if (token.isBlank()) throw new IllegalStateException("MVola token endpoint returned an empty access_token");
            cachedToken = new CachedToken(token, Instant.now().plusSeconds(Math.max(1L, expiresIn - 60L)));
            return token;
        } catch (RestClientResponseException exception) {
            throw providerException(exception);
        }
    }

    private void validatePaymentRequest(PaymentRequest request) {
        if (request == null) throw new IllegalArgumentException("request is required");
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be greater than zero");
        }
        requireText(request.description(), "description");
        requireText(request.transactionReference(), "transactionReference");
        requireText(request.customerMsisdn(), "customerMsisdn");
        validateConfiguration();
    }

    private void validateConfiguration() {
        if (baseUrl.isBlank() || clientKey.isBlank() || clientSecret.isBlank()
                || merchantMsisdn.isBlank() || partnerName.isBlank()) {
            throw new IllegalStateException("MVola base URL, client credentials, merchant MSISDN and partner name must be configured");
        }
        if (production && !baseUrl.startsWith("https://")) {
            throw new IllegalStateException("MVOLA_BASE_URL must use HTTPS in production");
        }
        if (!List.of("FR", "MG").contains(userLanguage)) {
            throw new IllegalStateException("MVOLA_USER_LANGUAGE must be FR or MG");
        }
    }

    private static MvolaProviderException providerException(RestClientResponseException exception) {
        return new MvolaProviderException(
                "MVola API request failed with HTTP " + exception.getStatusCode().value(),
                exception.getStatusCode().value(),
                exception
        );
    }

    private static Map<String, String> keyValue(String key, String value) {
        return Map.of("key", key, "value", value);
    }

    private static String stringValue(Map<?, ?> response, String key) {
        Object value = response.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private static long numberValue(Object value, long defaultValue) {
        if (value instanceof Number number) return number.longValue();
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    private static String trimTrailingSlash(String value) {
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required");
    }

    public record PaymentRequest(
            BigDecimal amount,
            String description,
            String transactionReference,
            String customerMsisdn,
            String callbackUrl,
            List<KeyValue> metadata
    ) {}

    public record KeyValue(String key, String value) {}

    public record InitiationResponse(String status, String serverCorrelationId, String notificationMethod, int httpStatus) {}

    public record TransactionStatus(
            String status,
            String serverCorrelationId,
            String notificationMethod,
            String objectReference,
            int httpStatus
    ) {}

    public static class MvolaProviderException extends RuntimeException {
        private final int httpStatus;

        public MvolaProviderException(String message, int httpStatus, Throwable cause) {
            super(message, cause);
            this.httpStatus = httpStatus;
        }

        public int getHttpStatus() {
            return httpStatus;
        }
    }

    private record CachedToken(String value, Instant expiresAt) {}
}
