package org.example.nova_payment_service.service;

import com.stripe.exception.StripeException;
import org.example.nova_payment_service.dto.AdminRefundResponse;
import org.example.nova_payment_service.dto.PaymentTransactionMethod;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.dto.RefundStatus;
import org.example.nova_payment_service.entity.PaymentMethod;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.entity.Refund;
import org.example.nova_payment_service.provider.MvolaPayoutProvider;
import org.example.nova_payment_service.provider.OrangeMoneyPayoutProvider;
import org.example.nova_payment_service.provider.PayoutProvider;
import org.example.nova_payment_service.provider.StripeProvider;
import org.example.nova_payment_service.repository.PaymentRepository;
import org.example.nova_payment_service.repository.ProviderWebhookRepository;
import org.example.nova_payment_service.repository.RefundRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class RefundService {
    private static final String UNKNOWN_PROVIDER_OUTCOME =
            "Provider outcome is unknown; retry with the same Idempotency-Key.";

    private final ProviderWebhookRepository transactions;
    private final RefundRepository refunds;
    private final PaymentRepository paymentMethods;
    private final StripeProvider stripeProvider;
    private final MvolaPayoutProvider mvolaPayoutProvider;
    private final OrangeMoneyPayoutProvider orangeMoneyPayoutProvider;
    private final PaymentSettlementService settlementService;
    private final SellerBalanceService sellerBalanceService;
    private final OrderStatusCallbackService callbackService;
    private final TransactionTemplate transactionTemplate;

    public RefundService(
            ProviderWebhookRepository transactions,
            RefundRepository refunds,
            PaymentRepository paymentMethods,
            StripeProvider stripeProvider,
            MvolaPayoutProvider mvolaPayoutProvider,
            OrangeMoneyPayoutProvider orangeMoneyPayoutProvider,
            PaymentSettlementService settlementService,
            SellerBalanceService sellerBalanceService,
            OrderStatusCallbackService callbackService,
            PlatformTransactionManager transactionManager
    ) {
        this.transactions = transactions;
        this.refunds = refunds;
        this.paymentMethods = paymentMethods;
        this.stripeProvider = stripeProvider;
        this.mvolaPayoutProvider = mvolaPayoutProvider;
        this.orangeMoneyPayoutProvider = orangeMoneyPayoutProvider;
        this.settlementService = settlementService;
        this.sellerBalanceService = sellerBalanceService;
        this.callbackService = callbackService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public AdminRefundResponse requestFullRefund(UUID transactionId, String idempotencyKey, String reason) {
        validateIdempotencyKey(idempotencyKey);
        RefundOperation operation = transactionTemplate.execute(status ->
                prepareRefund(transactionId, idempotencyKey.trim(), reason));
        if (operation == null) throw new IllegalStateException("Refund request transaction returned no result.");
        if (!operation.executeProvider()) return toResponse(operation.refund());

        try {
            ProviderResult result = executeProviderRefund(operation);
            if (result.completed()) {
                completeRefund(operation.refund().getId(), result.providerReference());
            } else if (result.failed()) {
                failRefund(operation.refund().getId(), result.failureReason(), result.providerReference());
            } else {
                updatePendingRefund(
                        operation.refund().getId(),
                        result.providerReference(),
                        "Refund transfer is awaiting provider confirmation."
                );
            }
        } catch (StripeException | RestClientException exception) {
            updatePendingRefund(operation.refund().getId(), null, UNKNOWN_PROVIDER_OUTCOME);
        }

        return getRefundResponse(operation.refund().getId());
    }

    public boolean handleMockPayoutCallback(
            UUID refundId,
            String provider,
            String status,
            BigDecimal amount,
            String failureReason,
            String providerReference
    ) {
        Optional<RefundOperation> operation = transactionTemplate.execute(transactionStatus -> {
            Refund initialRefund = refunds.findById(refundId).orElse(null);
            if (initialRefund == null) return Optional.empty();
            PaymentTransaction transaction = transactions.findByIdForUpdate(initialRefund.getTransactionId())
                    .orElseThrow(() -> new IllegalStateException("Refund payment transaction was not found."));
            Refund refund = refunds.findByIdForUpdate(refundId)
                    .orElseThrow(() -> new IllegalStateException("Refund record disappeared."));
            if (!transaction.getId().equals(refund.getTransactionId())) {
                throw new IllegalStateException("Refund transaction identity changed unexpectedly.");
            }
            return Optional.of(new RefundOperation(refund, transaction, null, false));
        });
        if (operation == null || operation.isEmpty()) return false;

        RefundOperation current = operation.get();
        if (current.refund().getAmount().compareTo(amount) != 0
                || !expectedMobileProvider(current.transaction().getMethod()).equalsIgnoreCase(provider)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refund callback does not match the requested transfer.");
        }
        if (current.refund().getStatus() == RefundStatus.processed
                || current.refund().getStatus() == RefundStatus.failed) {
            return true;
        }

        if ("COMPLETED".equalsIgnoreCase(status)) {
            completeRefund(
                    refundId,
                    providerReference == null ? current.refund().getProviderReference() : providerReference
            );
        } else if ("FAILED".equalsIgnoreCase(status)) {
            failRefund(
                    refundId,
                    failureReason,
                    providerReference == null ? current.refund().getProviderReference() : providerReference
            );
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported refund callback status.");
        }
        return true;
    }

    private RefundOperation prepareRefund(UUID transactionId, String idempotencyKey, String reason) {
        Optional<Refund> previous = refunds.findByIdempotencyKey(idempotencyKey);
        if (previous.isPresent()) {
            Refund refund = previous.get();
            if (!refund.getTransactionId().equals(transactionId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was already used for another refund.");
            }
            if (refund.getStatus() != RefundStatus.requested) {
                return new RefundOperation(refund, null, null, false);
            }
        }

        PaymentTransaction transaction = transactions.findByIdForUpdate(transactionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment transaction not found."));
        previous = refunds.findByIdempotencyKey(idempotencyKey);
        if (previous.isPresent() && !previous.get().getTransactionId().equals(transactionId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was already used for another refund.");
        }
        if (previous.isPresent() && previous.get().getStatus() != RefundStatus.requested) {
            return new RefundOperation(previous.get(), transaction, null, false);
        }
        if (transaction.getStatus() != PaymentTransactionStatus.completed) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only completed payment transactions can be refunded.");
        }

        Refund existing = previous.orElse(null);
        if (existing != null) {
            existing = refunds.findByIdForUpdate(existing.getId())
                    .orElseThrow(() -> new IllegalStateException("Refund record disappeared."));
            if (existing.getStatus() != RefundStatus.requested) {
                return new RefundOperation(existing, transaction, null, false);
            }
        }
        if (existing == null) {
            if (refunds.findFirstByTransactionIdAndStatusOrderByCreatedAtDesc(
                    transactionId, RefundStatus.requested).isPresent()
                    || refunds.sumByTransactionIdAndStatus(transactionId, RefundStatus.processed)
                    .compareTo(BigDecimal.ZERO) > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A refund is already pending or has been processed.");
            }
        }

        if (transaction.getSellerBalanceSettledAt() == null) {
            settlementService.settleCompletedTransaction(transactionId);
        }

        callbackService.validateConfiguration();
        PaymentMethod paymentMethod = prepareProvider(transaction);
        Refund refund = existing;
        if (refund == null) {
            refund = new Refund();
            refund.setId(UUID.randomUUID());
            refund.setTransactionId(transactionId);
            refund.setAmount(transaction.getAmount());
            refund.setReason(normalizeReason(reason));
            refund.setStatus(RefundStatus.requested);
            refund.setIdempotencyKey(idempotencyKey);
            refund.setCreatedAt(Instant.now());
            refund = refunds.saveAndFlush(refund);
        }
        return new RefundOperation(refund, transaction, paymentMethod, true);
    }

    private PaymentMethod prepareProvider(PaymentTransaction transaction) {
        return switch (transaction.getMethod()) {
            case card -> {
                if (transaction.getProviderReference() == null || transaction.getProviderReference().isBlank()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "The original Stripe payment reference is unavailable.");
                }
                stripeProvider.validateConfiguration();
                yield null;
            }
            case mvola, orange_money -> {
                PaymentMethod paymentMethod = paymentMethods
                        .findByIdAndUserId(transaction.getPaymentMethodId(), transaction.getBuyerId())
                        .filter(PaymentMethod::isVerified)
                        .filter(method -> method.getPhone() != null && !method.getPhone().isBlank())
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "The verified original mobile payment number is unavailable."
                        ));
                payoutProvider(transaction.getMethod()).validateConfiguration();
                yield paymentMethod;
            }
            case cod -> throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cash-on-delivery transactions cannot be refunded through the payment provider."
            );
        };
    }

    private ProviderResult executeProviderRefund(RefundOperation operation) throws StripeException {
        PaymentTransaction transaction = operation.transaction();
        Refund refund = operation.refund();
        if (transaction.getMethod() == PaymentTransactionMethod.card) {
            long amount = refund.getAmount().setScale(0, RoundingMode.UNNECESSARY).longValueExact();
            com.stripe.model.Refund response = stripeProvider.refundPaymentIntent(
                    transaction.getProviderReference(),
                    amount,
                    refund.getIdempotencyKey()
            );
            String status = response.getStatus();
            return new ProviderResult(
                    "succeeded".equalsIgnoreCase(status),
                    "failed".equalsIgnoreCase(status),
                    response.getId(),
                    "failed".equalsIgnoreCase(status) ? "Stripe rejected the refund." : null
            );
        }

        PayoutProvider.PayoutResult response = payoutProvider(transaction.getMethod()).execute(
                refund.getAmount(),
                operation.paymentMethod().getPhone(),
                "nova-refund-" + refund.getId(),
                "refund:" + refund.getIdempotencyKey(),
                refund.getId()
        );
        return new ProviderResult(
                response.completed(),
                response.failed(),
                response.providerReference(),
                boundedFailureReason(response.failureReason())
        );
    }

    private UUID completeRefund(UUID refundId, String providerReference) {
        UUID transactionId = transactionTemplate.execute(status -> {
            Refund initialRefund = refunds.findById(refundId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Refund not found."));
            PaymentTransaction transaction = transactions.findByIdForUpdate(initialRefund.getTransactionId())
                    .orElseThrow(() -> new IllegalStateException("Refund payment transaction was not found."));
            Refund refund = refunds.findByIdForUpdate(refundId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Refund not found."));
            if (!transaction.getId().equals(refund.getTransactionId())) {
                throw new IllegalStateException("Refund transaction identity changed unexpectedly.");
            }
            if (refund.getStatus() == RefundStatus.processed) return transaction.getId();
            if (refund.getStatus() == RefundStatus.failed) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A failed refund cannot be completed.");
            }
            if (transaction.getStatus() != PaymentTransactionStatus.completed
                    && transaction.getStatus() != PaymentTransactionStatus.refunded) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment transaction is no longer refundable.");
            }

            sellerBalanceService.debitRefund(
                    refund.getId(),
                    transaction.getId(),
                    transaction.getSellerId(),
                    transaction.getAmount().subtract(transaction.getCommission()),
                    transaction.getCommission()
            );
            transaction.setStatus(PaymentTransactionStatus.refunded);
            transaction.setUpdatedAt(Instant.now());
            refund.setStatus(RefundStatus.processed);
            refund.setProviderReference(providerReference);
            refund.setFailureReason(null);
            refund.setProcessedAt(Instant.now());
            refunds.save(refund);
            transactions.save(transaction);
            return transaction.getId();
        });
        if (transactionId == null) throw new IllegalStateException("Refund completion transaction returned no result.");
        callbackService.deliverPendingStatus(transactionId);
        return transactionId;
    }

    private void failRefund(UUID refundId, String failureReason, String providerReference) {
        transactionTemplate.executeWithoutResult(status -> {
            Refund refund = refunds.findByIdForUpdate(refundId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Refund not found."));
            if (refund.getStatus() == RefundStatus.processed) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A processed refund cannot be marked failed.");
            }
            refund.setStatus(RefundStatus.failed);
            refund.setProviderReference(providerReference);
            refund.setFailureReason(boundedFailureReason(failureReason));
            refunds.save(refund);
        });
    }

    private void updatePendingRefund(UUID refundId, String providerReference, String failureReason) {
        transactionTemplate.executeWithoutResult(status -> {
            Refund refund = refunds.findByIdForUpdate(refundId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Refund not found."));
            if (refund.getStatus() != RefundStatus.requested) return;
            if (providerReference != null && !providerReference.isBlank()) {
                refund.setProviderReference(providerReference);
            }
            refund.setFailureReason(boundedFailureReason(failureReason));
            refunds.save(refund);
        });
    }

    private AdminRefundResponse getRefundResponse(UUID refundId) {
        Refund refund = refunds.findById(refundId)
                .orElseThrow(() -> new IllegalStateException("Refund record disappeared."));
        return toResponse(refund);
    }

    private static AdminRefundResponse toResponse(Refund refund) {
        return new AdminRefundResponse(
                refund.getId(),
                refund.getTransactionId(),
                refund.getAmount(),
                refund.getStatus(),
                refund.getProviderReference(),
                refund.getFailureReason(),
                refund.getCreatedAt(),
                refund.getProcessedAt()
        );
    }

    private PayoutProvider payoutProvider(PaymentTransactionMethod method) {
        return switch (method) {
            case mvola -> mvolaPayoutProvider;
            case orange_money -> orangeMoneyPayoutProvider;
            default -> throw new ResponseStatusException(HttpStatus.CONFLICT, "Unsupported refund provider.");
        };
    }

    private static String expectedMobileProvider(PaymentTransactionMethod method) {
        return switch (method) {
            case mvola -> "MVOLA";
            case orange_money -> "ORANGE_MONEY";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported refund provider callback.");
        };
    }

    private static void validateIdempotencyKey(String value) {
        if (value == null || value.isBlank() || value.length() > 128) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Idempotency-Key is required and must be at most 128 characters."
            );
        }
    }

    private static String normalizeReason(String reason) {
        if (reason == null || reason.isBlank()) return null;
        if (reason.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refund reason must be at most 500 characters.");
        }
        return reason.trim();
    }

    private static String boundedFailureReason(String reason) {
        if (reason == null || reason.isBlank()) return null;
        return reason.replaceAll("[\\r\\n\\t]", " ").substring(0, Math.min(500, reason.length()));
    }

    private record RefundOperation(
            Refund refund,
            PaymentTransaction transaction,
            PaymentMethod paymentMethod,
            boolean executeProvider
    ) {}

    private record ProviderResult(boolean completed, boolean failed, String providerReference, String failureReason) {}
}
