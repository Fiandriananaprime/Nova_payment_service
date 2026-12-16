package org.example.nova_payment_service.service;

import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class StripeWebhookServiceTest {
    @Test
    void rejectsWebhookWithoutAConfiguredSigningSecret() {
        ProviderWebhookRepository repository = mock(ProviderWebhookRepository.class);
        StripeWebhookService service = new StripeWebhookService(
                repository,
                mock(OrderStatusCallbackService.class),
                mock(PaymentSettlementService.class),
                ""
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.receive("{}", "t=1,v1=invalid")
        );

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsInvalidStripeSignaturesBeforeDatabaseAccess() {
        ProviderWebhookRepository repository = mock(ProviderWebhookRepository.class);
        StripeWebhookService service = new StripeWebhookService(
                repository,
                mock(OrderStatusCallbackService.class),
                mock(PaymentSettlementService.class),
                "whsec_test_secret"
        );
        String payload = """
                {
                  "id": "evt_test",
                  "object": "event",
                  "api_version": "2025-01-27.acacia",
                  "created": 1730000000,
                  "data": {"object": {"id": "pi_test", "object": "payment_intent"}},
                  "livemode": false,
                  "pending_webhooks": 1,
                  "type": "payment_intent.succeeded"
                }
                """;

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.receive(payload, "t=1,v1=invalid")
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
        verifyNoInteractions(repository);
    }
}
