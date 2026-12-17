package org.example.nova_payment_service.controller;

import jakarta.validation.Valid;
import org.example.nova_payment_service.client.SellerStoreClient;
import org.example.nova_payment_service.dto.PayoutDto;
import org.example.nova_payment_service.service.PayoutService;
import org.example.nova_payment_service.validator.RequestPayout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/seller/payouts")
public class PayoutController {
    private final PayoutService payoutService;
    private final SellerStoreClient sellerStoreClient;

    public PayoutController(PayoutService payoutService) {
        this(payoutService, null);
    }

    @Autowired
    public PayoutController(PayoutService payoutService, SellerStoreClient sellerStoreClient) {
        this.payoutService = payoutService;
        this.sellerStoreClient = sellerStoreClient;
    }

    private UUID resolveSellerStoreId(UUID userId) {
        return sellerStoreClient == null ? userId : sellerStoreClient.resolveStoreId(userId);
    }

    @GetMapping
    public Page<PayoutDto> getPayoutsHistory(
            @RequestHeader("x-user-id") UUID sellerId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "limit", defaultValue = "20") int limit
    ) {
        return payoutService.listPayoutsBySellerId(
                resolveSellerStoreId(sellerId),
                PageRequest.of(page, limit)
        );
    }

    @PostMapping
    public PayoutDto requestPayout(
            @RequestHeader("x-user-id") UUID sellerId,
            @RequestHeader("Idempotency-key") UUID idempotencyKey,
            @Valid @RequestBody RequestPayout requestPayout
    ) {
        return payoutService.requestPayout(
                resolveSellerStoreId(sellerId),
                idempotencyKey,
                requestPayout
        );
    }
}
