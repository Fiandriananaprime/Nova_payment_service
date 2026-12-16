package org.example.nova_payment_service.controller;

import com.stripe.exception.StripeException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.nova_payment_service.dto.OrderPaymentResponse;
import org.example.nova_payment_service.security.InternalServiceTokenVerifier;
import org.example.nova_payment_service.service.OrderCheckoutService;
import org.example.nova_payment_service.validator.OrderPaymentRequest;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/internal/orders")
@RequiredArgsConstructor
public class OrderCheckoutController {
    private final InternalServiceTokenVerifier tokenVerifier;
    private final OrderCheckoutService checkoutService;

    @PostMapping("/{orderId}/payments")
    public OrderPaymentResponse initiatePayment(
            @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
            @PathVariable UUID orderId,
            @Valid @RequestBody OrderPaymentRequest request
    ) throws StripeException {
        tokenVerifier.requireValid(token);
        return checkoutService.initiate(orderId, request);
    }
}
