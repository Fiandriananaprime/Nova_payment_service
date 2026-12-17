package org.example.nova_payment_service.service;

import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.client.PlatformCommissionClient;
import org.example.nova_payment_service.dto.OrderPaymentResponse;
import org.example.nova_payment_service.dto.PaymentMethodType;
import org.example.nova_payment_service.dto.PaymentTransactionMethod;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentMethod;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.exception.PaymentMethodNotFound;
import org.example.nova_payment_service.provider.MvolaProviderClient;
import org.example.nova_payment_service.provider.OrangeMoneyProviderClient;
import org.example.nova_payment_service.provider.StripeProvider;
import org.example.nova_payment_service.repository.PaymentRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.validator.OrderPaymentRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderCheckoutService {
    private final PaymentRepository paymentMethodRepository;
    private final ProviderWebhookRepository transactionRepository;
    private final CheckoutReservationService reservationService;
    private final MvolaProviderClient mvolaProvider;
    private final OrangeMoneyProviderClient orangeMoneyProvider;
    private final StripeProvider stripeProvider;
    private final PlatformCommissionClient commissionClient;
    private final PaymentSettlementService settlementService;
    private final OrderStatusCallbackService callbackService;

    @Value("${payments.providers.mvola.callback-url:}")
    private String mvolaCallbackUrl;

    @Value("${payments.providers.orange-money.notification-url:}")
    private String orangeNotificationUrl;

    @Value("${payments.providers.orange-money.return-url:}")
    private String orangeReturnUrl;

    @Value("${payments.providers.orange-money.cancel-url:}")
    private String orangeCancelUrl;

    @Value("${payments.webhooks.stripe-secret:}")
    private String stripeWebhookSecret;

    public OrderPaymentResponse initiate(UUID orderId, OrderPaymentRequest request) throws StripeException {
        callbackService.validateConfiguration();
        String requestHash = requestHash(request);
        Optional<PaymentTransaction> existing = transactionRepository.findFirstByOrderIdOrderByCreatedAtDesc(orderId);
        boolean retryProviderInitiation = false;
        if (existing.isPresent()) {
            PaymentTransaction current = existing.get();
            if (current.getCheckoutRequestHash() == null
                    || !current.getCheckoutRequestHash().trim().equals(requestHash)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Order already has a different payment transaction");
            }
            settlementService.settleCompletedTransaction(current.getId());
            boolean providerRejectedInitiation =
                    current.getStatus() == PaymentTransactionStatus.failed
                            && "Provider rejected payment initiation".equals(current.getFailureReason());
            retryProviderInitiation = current.getProviderReference() == null
                    && current.getProviderActionUrl() == null
                    && ((current.getStatus() == PaymentTransactionStatus.pending
                            && current.getFailureReason() != null)
                        || providerRejectedInitiation);
            if (!retryProviderInitiation) {
                return existingResponse(current, requestHash);
            }
        }

        PaymentMethod paymentMethod = paymentMethodRepository
                .findByIdAndUserId(request.paymentMethodId(), request.buyerId())
                .orElseThrow(() -> new PaymentMethodNotFound("Payment method not found"));
        validatePaymentMethod(paymentMethod, request);
        validateProviderConfiguration(request.paymentMethod());
        BigDecimal commission = CommissionCalculator.calculate(
                request.amount(),
                commissionClient.getCommissionRate()
        );

        PaymentTransaction transaction;
        if (existing.isPresent()) {
            transaction = existing.get();
        } else {
            CheckoutReservationService.Reservation reservation;
            try {
                reservation = reservationService.reserve(
                        orderId,
                        request.buyerId(),
                        request.sellerId(),
                        request.amount(),
                        commission,
                        request.paymentMethod(),
                        request.paymentMethodId(),
                        requestHash
                );
            } catch (DataIntegrityViolationException exception) {
                PaymentTransaction concurrent = transactionRepository
                        .findFirstByOrderIdOrderByCreatedAtDesc(orderId)
                        .orElseThrow(() -> exception);
                return existingResponse(concurrent, requestHash);
            }

            transaction = reservation.transaction();
            if (!reservation.created()) {
                return existingResponse(transaction, requestHash);
            }
        }

        ProviderInitiation result;
        try {
            result = initiateWithProvider(orderId, transaction, paymentMethod, request, retryProviderInitiation);
        } catch (StripeException | RuntimeException exception) {
            transactionRepository.recordCheckoutProviderResult(
                    transaction.getId(),
                    PaymentTransactionStatus.pending.name(),
                    null,
                    null,
                    null,
                    "Provider initiation failed; retry required"
            );
            throw exception;
        }
        transactionRepository.recordCheckoutProviderResult(
                transaction.getId(),
                result.status().name(),
                result.providerReference(),
                result.notificationTokenHash(),
                result.actionUrl(),
                result.status() == PaymentTransactionStatus.failed ? "Provider rejected payment initiation" : null
        );
        if (result.status() == PaymentTransactionStatus.completed) {
            settlementService.settleCompletedTransaction(transaction.getId());
        }
        callbackService.deliverPendingStatus(transaction.getId());

        PaymentTransaction updated = transactionRepository.findById(transaction.getId())
                .orElseThrow(() -> new IllegalStateException("Payment transaction disappeared after provider initiation"));
        return response(updated, result.clientSecret());
    }

    private ProviderInitiation initiateWithProvider(
            UUID orderId,
            PaymentTransaction transaction,
            PaymentMethod paymentMethod,
            OrderPaymentRequest request,
            boolean providerRetry
    ) throws StripeException {
        return switch (request.paymentMethod()) {
            case mvola -> initiateMvola(orderId, transaction, paymentMethod);
            case orange_money -> initiateOrange(orderId, transaction);
            case card -> initiateStripe(transaction, paymentMethod, request, providerRetry);
            case cod -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cash on delivery is not supported for online checkout");
        };
    }

    private ProviderInitiation initiateMvola(
            UUID orderId,
            PaymentTransaction transaction,
            PaymentMethod paymentMethod
    ) {
        MvolaProviderClient.InitiationResponse response = mvolaProvider.initiatePayment(
                new MvolaProviderClient.PaymentRequest(
                        transaction.getAmount(),
                        "NovaMarket order " + orderId,
                        transaction.getId().toString(),
                        paymentMethod.getPhone(),
                        mvolaCallbackUrl,
                        List.of(new MvolaProviderClient.KeyValue("orderId", orderId.toString()))
                )
        );
        return new ProviderInitiation(
                providerStatus(response.status()),
                blankToNull(response.serverCorrelationId()),
                null,
                null,
                null
        );
    }

    private ProviderInitiation initiateOrange(UUID orderId, PaymentTransaction transaction) {
        OrangeMoneyProviderClient.WebPaymentResponse response = orangeMoneyProvider.createWebPayment(
                new OrangeMoneyProviderClient.WebPaymentRequest(
                        orderId.toString(),
                        transaction.getAmount(),
                        orangeReturnUrl,
                        orangeCancelUrl,
                        orangeNotificationUrl,
                        "fr",
                        transaction.getId().toString()
                )
        );
        PaymentTransactionStatus status = response.status() >= 200
                && response.status() < 300
                && !isBlank(response.paymentUrl())
                ? PaymentTransactionStatus.pending
                : PaymentTransactionStatus.failed;
        return new ProviderInitiation(
                status,
                blankToNull(response.payToken()),
                blankToNull(response.notificationToken()) == null ? null : sha256(response.notificationToken()),
                blankToNull(response.paymentUrl()),
                null
        );
    }

    private ProviderInitiation initiateStripe(
            PaymentTransaction transaction,
            PaymentMethod paymentMethod,
            OrderPaymentRequest request,
            boolean providerRetry
    ) throws StripeException {
        long amount = transaction.getAmount().setScale(0, RoundingMode.UNNECESSARY).longValueExact();
        String providerIdempotencyKey = providerRetry
                ? request.idempotencyKey() + ":" + transaction.getId() + ":" + UUID.randomUUID()
                : request.idempotencyKey();
        PaymentIntent paymentIntent = stripeProvider.createPaymentIntent(
                amount,
                "mga",
                paymentMethod.getProviderPaymentMethodId(),
                "NovaMarket order " + transaction.getOrderId(),
                providerIdempotencyKey
        );
        PaymentTransactionStatus status = stripeStatus(paymentIntent.getStatus());
        return new ProviderInitiation(
                status,
                paymentIntent.getId(),
                null,
                null,
                status == PaymentTransactionStatus.pending ? paymentIntent.getClientSecret() : null
        );
    }

    private OrderPaymentResponse existingResponse(PaymentTransaction transaction, String requestHash) throws StripeException {
        if (transaction.getCheckoutRequestHash() == null || !transaction.getCheckoutRequestHash().trim().equals(requestHash)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order already has a different payment transaction");
        }
        callbackService.deliverPendingStatus(transaction.getId());
        String clientSecret = null;
        if (transaction.getMethod() == PaymentTransactionMethod.card
                && transaction.getStatus() == PaymentTransactionStatus.pending
                && !isBlank(transaction.getProviderReference())) {
            PaymentIntent intent = stripeProvider.getPaymentIntent(transaction.getProviderReference());
            clientSecret = intent.getClientSecret();
        }
        return response(transaction, clientSecret);
    }

    private OrderPaymentResponse response(PaymentTransaction transaction, String clientSecret) {
        String providerReference = transaction.getMethod() == PaymentTransactionMethod.orange_money
                ? null : transaction.getProviderReference();
        return new OrderPaymentResponse(
                transaction.getStatus().name(),
                transaction.getId(),
                providerReference,
                transaction.getProviderActionUrl(),
                clientSecret
        );
    }

    private void validatePaymentMethod(PaymentMethod paymentMethod, OrderPaymentRequest request) {
        PaymentMethodType expectedType = switch (request.paymentMethod()) {
            case mvola -> PaymentMethodType.mvola;
            case orange_money -> PaymentMethodType.orange_money;
            case card -> PaymentMethodType.card;
            case cod -> null;
        };
        if (expectedType == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cash on delivery is not supported for online checkout");
        }
        if (paymentMethod.getType() != expectedType) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment method type does not match paymentMethod");
        }
        if (!paymentMethod.isVerified()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment method must be verified");
        }
        if (expectedType != PaymentMethodType.card && isBlank(paymentMethod.getPhone())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verified mobile payment method has no phone number");
        }
        if (request.paymentPhoneNumber() != null
                && !request.paymentPhoneNumber().isBlank()
                && !request.paymentPhoneNumber().trim().equals(paymentMethod.getPhone())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "paymentPhoneNumber must match the verified saved payment method"
            );
        }
        if (expectedType == PaymentMethodType.card && isBlank(paymentMethod.getProviderPaymentMethodId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verified card has no provider payment method");
        }
        if (request.paymentMethod() == PaymentTransactionMethod.card) {
            try {
                request.amount().setScale(0, RoundingMode.UNNECESSARY).longValueExact();
            } catch (ArithmeticException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Card checkout amount must be a whole MGA amount");
            }
        }
    }

    private void validateProviderConfiguration(PaymentTransactionMethod method) {
        if (method == PaymentTransactionMethod.mvola && isBlank(mvolaCallbackUrl)) {
            throw new IllegalStateException("MVOLA_CALLBACK_URL must be configured");
        }
        if (method == PaymentTransactionMethod.orange_money
                && (isBlank(orangeNotificationUrl) || isBlank(orangeReturnUrl) || isBlank(orangeCancelUrl))) {
            throw new IllegalStateException("Orange Money notification, return and cancel URLs must be configured");
        }
        if (method == PaymentTransactionMethod.card && isBlank(stripeWebhookSecret)) {
            throw new IllegalStateException("STRIPE_WEBHOOK_SECRET must be configured");
        }
    }

    private static PaymentTransactionStatus providerStatus(String status) {
        String normalized = status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
        if (List.of("completed", "success", "successful", "succeeded").contains(normalized)) {
            return PaymentTransactionStatus.completed;
        }
        if (List.of("failed", "failure", "rejected", "cancelled", "canceled").contains(normalized)) {
            return PaymentTransactionStatus.failed;
        }
        return PaymentTransactionStatus.pending;
    }

    private static PaymentTransactionStatus stripeStatus(String status) {
        return switch (status == null ? "" : status) {
            case "succeeded" -> PaymentTransactionStatus.completed;
            case "canceled", "requires_payment_method" -> PaymentTransactionStatus.failed;
            default -> PaymentTransactionStatus.pending;
        };
    }

    private static String requestHash(OrderPaymentRequest request) {
        String payload = String.join("\n",
                request.buyerId().toString(),
                request.sellerId().toString(),
                request.amount().stripTrailingZeros().toPlainString(),
                request.paymentMethod().name(),
                request.paymentMethodId().toString()
        );
        return sha256(payload);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private record ProviderInitiation(
            PaymentTransactionStatus status,
            String providerReference,
            String notificationTokenHash,
            String actionUrl,
            String clientSecret
    ) {
    }
}
