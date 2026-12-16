package org.example.nova_payment_service.service;

import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.dto.AdminPaymentTransactionResponse;
import org.example.nova_payment_service.dto.AdminRefundResponse;
import org.example.nova_payment_service.dto.PaymentTransactionStatus;
import org.example.nova_payment_service.entity.PaymentTransaction;
import org.example.nova_payment_service.repository.PaymentTransactionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AdminPaymentService {
    private final PaymentTransactionRepository repository;
    private final RefundService refundService;

    @Transactional(readOnly = true)
    public Page<AdminPaymentTransactionResponse> listTransactions(String role, int page, int limit) {
        requireAdmin(role);
        validatePage(page, limit);
        return repository.findAllByOrderByCreatedAtDesc(PageRequest.of(page - 1, limit))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public AdminPaymentTransactionResponse getTransaction(String role, UUID id) {
        requireAdmin(role);
        return repository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment transaction not found"));
    }

    public AdminRefundResponse refund(String role, UUID transactionId, String idempotencyKey, String reason) {
        requireAdmin(role);
        return refundService.requestFullRefund(transactionId, idempotencyKey, reason);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary(String role) {
        requireAdmin(role);
        var grouped = repository.summarizeByStatus();
        Map<PaymentTransactionStatus, Long> counts = new EnumMap<>(PaymentTransactionStatus.class);
        Map<PaymentTransactionStatus, BigDecimal> amounts = new EnumMap<>(PaymentTransactionStatus.class);
        Map<PaymentTransactionStatus, BigDecimal> commissions = new EnumMap<>(PaymentTransactionStatus.class);
        for (var status : PaymentTransactionStatus.values()) {
            counts.put(status, 0L);
            amounts.put(status, BigDecimal.ZERO);
            commissions.put(status, BigDecimal.ZERO);
        }
        for (var row : grouped) {
            counts.put(row.getStatus(), row.getTransactionCount());
            amounts.put(row.getStatus(), row.getAmount());
            commissions.put(row.getStatus(), row.getCommission());
        }
        return Map.of(
                "transactionCount", counts.values().stream().mapToLong(Long::longValue).sum(),
                "countByStatus", counts,
                "amountByStatus", amounts,
                "commissionByStatus", commissions
        );
    }

    private AdminPaymentTransactionResponse toResponse(PaymentTransaction transaction) {
        return new AdminPaymentTransactionResponse(
                transaction.getId(),
                transaction.getOrderId(),
                transaction.getBuyerId(),
                transaction.getSellerId(),
                transaction.getAmount(),
                transaction.getCommission(),
                transaction.getMethod(),
                transaction.getStatus(),
                transaction.getProviderTransactionReference(),
                transaction.getFailureReason(),
                transaction.getCreatedAt(),
                transaction.getUpdatedAt()
        );
    }

    private void requireAdmin(String role) {
        if (role == null || !(role.equalsIgnoreCase("admin") || role.equalsIgnoreCase("super_admin"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access is required");
        }
    }

    private void validatePage(int page, int limit) {
        if (page < 1 || limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be positive and limit must be between 1 and 100");
        }
    }
}
