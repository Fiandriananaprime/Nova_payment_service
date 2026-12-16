package org.example.nova_payment_service.controller;

import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.dto.AdminPaymentTransactionResponse;
import org.example.nova_payment_service.service.AdminPaymentService;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/payments")
public class AdminPaymentController {
    private final AdminPaymentService service;

    @GetMapping("/transactions")
    public Page<AdminPaymentTransactionResponse> listTransactions(
            @RequestHeader("x-user-id") UUID adminId,
            @RequestHeader("x-user-role") String role,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return service.listTransactions(role, page, limit);
    }

    @GetMapping("/transactions/{id}")
    public AdminPaymentTransactionResponse getTransaction(
            @RequestHeader("x-user-id") UUID adminId,
            @RequestHeader("x-user-role") String role,
            @PathVariable UUID id
    ) {
        return service.getTransaction(role, id);
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(
            @RequestHeader("x-user-id") UUID adminId,
            @RequestHeader("x-user-role") String role
    ) {
        return service.summary(role);
    }
}
