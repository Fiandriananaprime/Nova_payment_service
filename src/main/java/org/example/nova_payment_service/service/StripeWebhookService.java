package org.example.nova_payment_service.service;

import com.google.gson.JsonSyntaxException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;
import org.example.nova_payment_service.dto.ProviderWebhookResponse;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository.ProviderPaymentState;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

@Service
public class StripeWebhookService {
    private final ProviderWebhookRepository repository;
    private final OrderStatusCallbackService callbackService;
    private final PaymentSettlementService settlementService;
    private final String webhookSecret;

    public StripeWebhookService(
            ProviderWebhookRepository repository,
            OrderStatusCallbackService callbackService,
            PaymentSettlementService settlementService,
            @Value("${payments.webhooks.stripe-secret:}") String webhookSecret
    ) {
        this.repository = repository;
        this.callbackService = callbackService;
        this.settlementService = settlementService;
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret;
    }

    public ProviderWebhookResponse receive(String payload, String signature) {
        if (webhookSecret.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Stripe webhook authentication is not configured."
            );
        }
        if (payload == null || payload.isBlank() || signature == null || signature.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Stripe payload and signature are required.");
        }

        Event event;
        try {
            event = Webhook.constructEvent(payload, signature, webhookSecret);
        } catch (SignatureVerificationException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Stripe webhook signature.");
        } catch (JsonSyntaxException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Stripe event payload.");
        }

        String targetStatus = switch (event.getType()) {
            case "payment_intent.succeeded" -> "completed";
            case "payment_intent.payment_failed", "payment_intent.canceled" -> "failed";
            default -> null;
        };
        if (targetStatus == null) {
            return new ProviderWebhookResponse("ignored", true);
        }

        Optional<StripeObject> data = event.getDataObjectDeserializer().getObject();
        if (data.isEmpty() || !(data.get() instanceof PaymentIntent paymentIntent)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Stripe event does not contain a payment intent.");
        }

        int updated = repository.completeStripePayment(
                targetStatus,
                paymentIntent.getId(),
                paymentIntent.getId()
        );
        ProviderPaymentState state = repository.findStateByProviderReference("card", paymentIntent.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Stripe payment transaction not found."
                ));
        if (updated == 1 || targetStatus.equals(state.getStatus())) {
            if ("completed".equals(state.getStatus())) settlementService.settleCompletedTransaction(state.getId());
            callbackService.deliverPendingStatus(state.getId());
            return new ProviderWebhookResponse(state.getStatus(), updated == 0);
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Transaction already has a different final status.");
    }
}
