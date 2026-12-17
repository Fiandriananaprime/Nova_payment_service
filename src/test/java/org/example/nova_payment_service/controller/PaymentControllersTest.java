package org.example.nova_payment_service.controller;

import org.example.nova_payment_service.client.SellerStoreClient;
import org.example.nova_payment_service.dto.AdminRefundRequest;
import org.example.nova_payment_service.dto.AdminRefundResponse;
import org.example.nova_payment_service.dto.OrderPaymentResponse;
import org.example.nova_payment_service.dto.ProviderWebhookResponse;
import org.example.nova_payment_service.dto.RefundStatus;
import org.example.nova_payment_service.exception.InvalidCredentials;
import org.example.nova_payment_service.security.InternalServiceTokenVerifier;
import org.example.nova_payment_service.service.AdminPaymentService;
import org.example.nova_payment_service.service.OrderCheckoutService;
import org.example.nova_payment_service.service.PaymentMethodService;
import org.example.nova_payment_service.service.PayoutMethodService;
import org.example.nova_payment_service.service.PayoutService;
import org.example.nova_payment_service.service.ProviderWebhookService;
import org.example.nova_payment_service.service.RefundService;
import org.example.nova_payment_service.service.SellerBalanceService;
import org.example.nova_payment_service.service.StripeWebhookService;
import org.example.nova_payment_service.validator.VerifyPhoneRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentControllersTest {
    private final UUID userId = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();

    @Test
    void paymentAndPayoutControllersDelegateToServices() throws Exception {
        PaymentMethodService paymentMethodService = mock(PaymentMethodService.class);
        PaymentMethodController paymentMethods = new PaymentMethodController(paymentMethodService);
        paymentMethods.getAll(userId);
        verify(paymentMethodService).getAll(userId);
        paymentMethods.createPaymentMethod(userId, null);
        verify(paymentMethodService).create(userId, null);
        paymentMethods.updatePaymentMethod(userId, id, null);
        verify(paymentMethodService).update(userId, id, null);
        paymentMethods.confirmVerification(userId, id, new VerifyPhoneRequest("123456"));
        verify(paymentMethodService).confirmVerification(userId, id, "123456");
        paymentMethods.DeletePaymentMethod(userId, id);
        verify(paymentMethodService).deletePaymentMethod(userId, id);

        PayoutMethodService payoutMethodService = mock(PayoutMethodService.class);
        PayoutMethodController payoutMethods = new PayoutMethodController(payoutMethodService);
        payoutMethods.findAll(userId);
        verify(payoutMethodService).findPayoutMethodBySellerId(userId);
        payoutMethods.create(userId, null);
        verify(payoutMethodService).createPayoutMethod(userId, null);
        payoutMethods.update(id, null, userId);
        verify(payoutMethodService).updatePayoutMethod(userId, id, null);
        payoutMethods.delete(id, userId);
        verify(payoutMethodService).deletePayoutMethod(id, userId);

        PayoutService payoutService = mock(PayoutService.class);
        PayoutController payouts = new PayoutController(payoutService);
        payouts.getPayoutsHistory(userId, 1, 10);
        verify(payoutService).listPayoutsBySellerId(userId, PageRequest.of(1, 10));
        payouts.requestPayout(userId, id, null);
        verify(payoutService).requestPayout(userId, id, null);
    }

    @Test
    void payoutControllersResolveTheCanonicalStoreIdFromTheSellerUser() {
        SellerStoreClient sellerStoreClient = mock(SellerStoreClient.class);
        when(sellerStoreClient.resolveStoreId(userId)).thenReturn(id);

        PayoutMethodService payoutMethodService = mock(PayoutMethodService.class);
        PayoutMethodController payoutMethods = new PayoutMethodController(payoutMethodService, sellerStoreClient);
        payoutMethods.findAll(userId);
        verify(payoutMethodService).findPayoutMethodBySellerId(id);
        payoutMethods.delete(id, userId);
        verify(payoutMethodService).deletePayoutMethod(id, id);

        PayoutService payoutService = mock(PayoutService.class);
        PayoutController payouts = new PayoutController(payoutService, sellerStoreClient);
        payouts.getPayoutsHistory(userId, 0, 20);
        verify(payoutService).listPayoutsBySellerId(id, PageRequest.of(0, 20));
    }

    @Test
    void orderCheckoutControllerRequiresInternalTokenAndDelegates() throws Exception {
        InternalServiceTokenVerifier verifier = mock(InternalServiceTokenVerifier.class);
        OrderCheckoutService checkoutService = mock(OrderCheckoutService.class);
        OrderCheckoutController controller = new OrderCheckoutController(verifier, checkoutService);
        OrderPaymentResponse response = new OrderPaymentResponse("pending", id, "ref", "url", null);
        when(checkoutService.initiate(eq(id), any())).thenReturn(response);

        OrderPaymentResponse result = controller.initiatePayment("token", id, null);

        verify(verifier).requireValid("token");
        assertEquals(response, result);

        org.mockito.Mockito.clearInvocations(checkoutService);
        org.mockito.Mockito.doThrow(new org.springframework.web.server.ResponseStatusException(
                HttpStatus.UNAUTHORIZED, "bad token")).when(verifier).requireValid("bad");
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.initiatePayment("bad", id, null));
        verify(checkoutService, never()).initiate(eq(id), any());
    }

    @Test
    void adminPaymentControllerDelegatesQueriesAndMapsRefundStatus() {
        AdminPaymentService service = mock(AdminPaymentService.class);
        AdminPaymentController controller = new AdminPaymentController(service);

        controller.listTransactions(userId, "admin", 2, 10);
        verify(service).listTransactions("admin", 2, 10);
        controller.getTransaction(userId, "admin", id);
        verify(service).getTransaction("admin", id);
        controller.summary(userId, "super_admin");
        verify(service).summary("super_admin");

        AdminRefundResponse requested = new AdminRefundResponse(
                id, id, BigDecimal.TEN, RefundStatus.requested, null, null, null, null);
        when(service.refund(eq("admin"), eq(id), eq("key"), eq("reason"))).thenReturn(requested);
        ResponseEntity<AdminRefundResponse> accepted = controller.refund(
                userId, "admin", id, "key", new AdminRefundRequest("reason"));
        assertEquals(HttpStatus.ACCEPTED, accepted.getStatusCode());
        assertEquals(requested, accepted.getBody());

        AdminRefundResponse processed = new AdminRefundResponse(
                id, id, BigDecimal.TEN, RefundStatus.processed, null, null, null, null);
        when(service.refund("admin", id, "key2", null)).thenReturn(processed);
        ResponseEntity<AdminRefundResponse> ok = controller.refund(
                userId, "admin", id, "key2", new AdminRefundRequest(null));
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertEquals(processed, ok.getBody());
    }

    @Test
    void webhookControllersAndSellerBalanceControllerDelegate() {
        StripeWebhookService stripeService = mock(StripeWebhookService.class);
        ProviderWebhookResponse response = new ProviderWebhookResponse("processed", false);
        when(stripeService.receive("{payload}", "signature")).thenReturn(response);
        assertEquals(response, new StripeWebhookController(stripeService).receiveStripeWebhook("signature", "{payload}"));

        ProviderWebhookService providerService = mock(ProviderWebhookService.class);
        ProviderWebhookController provider = new ProviderWebhookController(providerService);
        when(providerService.receiveMvolaCallback("token", null)).thenReturn(response);
        when(providerService.receiveOrangeNotification(null)).thenReturn(response);
        assertEquals(response, provider.receiveMvolaCallback("token", null));
        assertEquals(response, provider.receiveOrangeNotification(null));

        SellerBalanceService balanceService = mock(SellerBalanceService.class);
        InternalPathController internal = new InternalPathController(balanceService);
        internal.setSellerBalance(userId, id);
        verify(balanceService).createSellerBalance(id);
        assertThrows(InvalidCredentials.class, () -> internal.setSellerBalance(null, id));
    }

    @Test
    void mockPayoutWebhookRequiresApiKeyAndRoutesCallbacks() {
        PayoutService payoutService = mock(PayoutService.class);
        RefundService refundService = mock(RefundService.class);
        MockPayoutWebhookController controller = new MockPayoutWebhookController(payoutService, refundService);
        ReflectionTestUtils.setField(controller, "expectedApiKey", "test-api-key");
        UUID payoutId = UUID.randomUUID();
        MockPayoutWebhookController.PayoutCallback callback = new MockPayoutWebhookController.PayoutCallback(
                payoutId, "ref", "mvola", "completed", null, BigDecimal.TEN, "MGA", "key");

        assertEquals(HttpStatus.UNAUTHORIZED, controller.receive(null, callback).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, controller.receive("wrong", callback).getStatusCode());
        MockPayoutWebhookController.PayoutCallback invalid =
                new MockPayoutWebhookController.PayoutCallback(
                        payoutId, "ref", "mvola", "completed", null, BigDecimal.ZERO, "MGA", "key");
        assertEquals(HttpStatus.BAD_REQUEST, controller.receive("test-api-key", invalid).getStatusCode());

        when(refundService.handleMockPayoutCallback(any(), any(), any(), any(), any(), any())).thenReturn(true);
        assertEquals(HttpStatus.NO_CONTENT, controller.receive("test-api-key", callback).getStatusCode());
        verify(refundService).handleMockPayoutCallback(
                payoutId, "mvola", "completed", BigDecimal.TEN, null, "ref");
        verify(payoutService, never()).handleMockPayoutCallback(any(), any(), any(), any(), any());

        when(refundService.handleMockPayoutCallback(any(), any(), any(), any(), any(), any())).thenReturn(false);
        assertEquals(HttpStatus.NO_CONTENT, controller.receive("test-api-key", callback).getStatusCode());
        verify(payoutService).handleMockPayoutCallback(payoutId, "mvola", "completed", BigDecimal.TEN, null);
    }
}
