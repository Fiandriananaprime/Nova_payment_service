package org.example.nova_payment_service.controller;

import jakarta.validation.Valid;
import org.example.nova_payment_service.client.SellerStoreClient;
import org.example.nova_payment_service.dto.PayoutMethodDto;
import org.example.nova_payment_service.service.PayoutMethodService;
import org.example.nova_payment_service.validator.CreatePayoutMethod;
import org.example.nova_payment_service.validator.PayoutUpdate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/seller/payout-methods")
public class PayoutMethodController {
    private final PayoutMethodService service;
    private final SellerStoreClient sellerStoreClient;

    public PayoutMethodController(PayoutMethodService service) {
        this(service, null);
    }

    @Autowired
    public PayoutMethodController(PayoutMethodService service, SellerStoreClient sellerStoreClient) {
        this.service = service;
        this.sellerStoreClient = sellerStoreClient;
    }

    private UUID resolveSellerStoreId(UUID userId) {
        return sellerStoreClient == null ? userId : sellerStoreClient.resolveStoreId(userId);
    }

    @GetMapping
    public List<PayoutMethodDto> findAll(
            @RequestHeader("x-user-id") UUID sellerId
    ) {
        return service.findPayoutMethodBySellerId(resolveSellerStoreId(sellerId));
    }

    @PostMapping
    public PayoutMethodDto create(
            @RequestHeader("x-user-id") UUID sellerId,
            @Valid @RequestBody CreatePayoutMethod body
    ) {
        return service.createPayoutMethod(resolveSellerStoreId(sellerId), body);
    }

    @PatchMapping("/{payoutMethodId}")
    public PayoutMethodDto update(
            @PathVariable("payoutMethodId") UUID pmId,
            @Valid @RequestBody PayoutUpdate request,
            @RequestHeader("x-user-id") UUID userId
    ) {
        return service.updatePayoutMethod(resolveSellerStoreId(userId), pmId, request);
    }

    @DeleteMapping("/{payoutMethodId}")
    public void delete(
            @PathVariable("payoutMethodId") UUID pmId,
            @RequestHeader("x-user-id") UUID userId
    ) {
        service.deletePayoutMethod(pmId, resolveSellerStoreId(userId));
    }
}
