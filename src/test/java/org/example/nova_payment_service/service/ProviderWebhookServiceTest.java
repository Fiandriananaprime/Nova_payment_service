package org.example.nova_payment_service.service;

import org.example.nova_payment_service.validator.MvolaCallbackRequest;
import org.example.nova_payment_service.validator.OrangeMoneyNotificationRequest;
import org.example.nova_payment_service.dto.ProviderWebhookResponse;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository.ProviderPaymentState;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProviderWebhookServiceTest {
    private static final String SECRET = "a".repeat(40);

    @Test
    void acceptsMvolaCallbackAndUpdatesPendingTransaction() {
        ProviderWebhookRepository repository = mock(ProviderWebhookRepository.class);
        OrderStatusCallbackService callbackService = mock(OrderStatusCallbackService.class);
        PaymentSettlementService settlementService = mock(PaymentSettlementService.class);
        when(repository.completeMvolaPayment("completed", "provider-transaction-id", "correlation-id")).thenReturn(1);
        ProviderPaymentState state = state("completed");
        when(repository.findStateByProviderReference("mvola", "correlation-id")).thenReturn(Optional.of(state));
        ProviderWebhookService service = new ProviderWebhookService(repository, callbackService, settlementService, SECRET);

        ProviderWebhookResponse response = service.receiveMvolaCallback(
                SECRET,
                new MvolaCallbackRequest("completed", "correlation-id", "provider-transaction-id")
        );

        assertEquals("completed", response.status());
        assertEquals(false, response.duplicate());
        verify(repository).completeMvolaPayment("completed", "provider-transaction-id", "correlation-id");
        verify(settlementService).settleCompletedTransaction(state.getId());
        verify(callbackService).deliverPendingStatus(state.getId());
    }

    @Test
    void acceptsOrangeSuccessAndPersistsUsingNotificationToken() {
        ProviderWebhookRepository repository = mock(ProviderWebhookRepository.class);
        OrderStatusCallbackService callbackService = mock(OrderStatusCallbackService.class);
        PaymentSettlementService settlementService = mock(PaymentSettlementService.class);
        when(repository.completeOrangeMoneyPayment(
                eq("completed"),
                eq("provider-transaction-id"),
                anyString()
        )).thenReturn(1);
        ProviderPaymentState state = state("completed");
        when(repository.findStateByNotificationTokenHash(anyString())).thenReturn(Optional.of(state));
        ProviderWebhookService service = new ProviderWebhookService(repository, callbackService, settlementService, SECRET);

        ProviderWebhookResponse response = service.receiveOrangeNotification(
                new OrangeMoneyNotificationRequest("SUCCESS", "opaque-notification-token", "provider-transaction-id")
        );

        assertEquals("completed", response.status());
        assertEquals(false, response.duplicate());
        verify(repository).completeOrangeMoneyPayment(
                eq("completed"),
                eq("provider-transaction-id"),
                anyString()
        );
        verify(settlementService).settleCompletedTransaction(state.getId());
        verify(callbackService).deliverPendingStatus(state.getId());
    }

    @Test
    void retriesOrderCallbackForDuplicateProviderNotification() {
        ProviderWebhookRepository repository = mock(ProviderWebhookRepository.class);
        OrderStatusCallbackService callbackService = mock(OrderStatusCallbackService.class);
        PaymentSettlementService settlementService = mock(PaymentSettlementService.class);
        when(repository.completeMvolaPayment("completed", null, "correlation-id")).thenReturn(0);
        ProviderPaymentState state = state("completed");
        when(repository.findStateByProviderReference("mvola", "correlation-id")).thenReturn(Optional.of(state));
        ProviderWebhookService service = new ProviderWebhookService(repository, callbackService, settlementService, SECRET);

        ProviderWebhookResponse response = service.receiveMvolaCallback(
                SECRET,
                new MvolaCallbackRequest("completed", "correlation-id", null)
        );

        assertEquals(true, response.duplicate());
        verify(callbackService).deliverPendingStatus(state.getId());
    }

    @Test
    void rejectsMvolaCallbackWhenSecretIsWrongWithoutQueryingDatabase() {
        ProviderWebhookRepository repository = mock(ProviderWebhookRepository.class);
        ProviderWebhookService service = new ProviderWebhookService(
                repository,
                mock(OrderStatusCallbackService.class),
                mock(PaymentSettlementService.class),
                SECRET);

        assertThrows(ResponseStatusException.class, () -> service.receiveMvolaCallback(
                "wrong-secret",
                new MvolaCallbackRequest("completed", "correlation-id", null)
        ));

        verifyNoInteractions(repository);
    }

    private static ProviderPaymentState state(String status) {
        ProviderPaymentState state = mock(ProviderPaymentState.class);
        when(state.getId()).thenReturn(UUID.randomUUID());
        when(state.getStatus()).thenReturn(status);
        return state;
    }
}
