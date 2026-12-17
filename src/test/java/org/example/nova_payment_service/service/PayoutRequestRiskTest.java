package org.example.nova_payment_service.service;

import org.example.nova_payment_service.dto.IdempotencyKeyStatus;
import org.example.nova_payment_service.dto.PayoutDto;
import org.example.nova_payment_service.dto.PayoutMethodType;
import org.example.nova_payment_service.dto.PayoutStatus;
import org.example.nova_payment_service.entity.IdempotencyKey;
import org.example.nova_payment_service.entity.Payout;
import org.example.nova_payment_service.entity.PayoutMethod;
import org.example.nova_payment_service.entity.SellerBalance;
import org.example.nova_payment_service.provider.MvolaPayoutProvider;
import org.example.nova_payment_service.provider.OrangeMoneyPayoutProvider;
import org.example.nova_payment_service.provider.PayoutProvider;
import org.example.nova_payment_service.repository.IdempotencyKeyRepository;
import org.example.nova_payment_service.repository.PayoutMethodRepository;
import org.example.nova_payment_service.repository.PayoutRepository;
import org.example.nova_payment_service.repository.SellerBalanceHistoryRepository;
import org.example.nova_payment_service.validator.RequestPayout;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PayoutRequestRiskTest {
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final SellerBalanceHistoryRepository history = mock(SellerBalanceHistoryRepository.class);
    private final IdempotencyKeyRepository idempotencyRepository = mock(IdempotencyKeyRepository.class);
    private final IdempotencyKeyService idempotencyKeyService = mock(IdempotencyKeyService.class);
    private final PayoutMethodRepository payoutMethods = mock(PayoutMethodRepository.class);
    private final SellerBalanceService balances = mock(SellerBalanceService.class);
    private final AccountEncryptionService encryption = mock(AccountEncryptionService.class);
    private final MvolaPayoutProvider mvola = mock(MvolaPayoutProvider.class);
    private final PayoutService service = new PayoutService(
            payouts, history, idempotencyRepository, idempotencyKeyService,
            payoutMethods, balances, encryption, mvola, mock(OrangeMoneyPayoutProvider.class));

    private final UUID sellerId = UUID.randomUUID();
    private final UUID payoutMethodId = UUID.randomUUID();
    private final BigDecimal amount = new BigDecimal("25");
    private IdempotencyKey idempotency;

    @BeforeEach
    void setUp() {
        idempotency = IdempotencyKey.builder()
                .id(UUID.randomUUID())
                .sellerId(sellerId)
                .idempotencyKey(UUID.randomUUID())
                .requestHash("hash")
                .status(IdempotencyKeyStatus.PROCESSING)
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        PayoutMethod method = PayoutMethod.builder()
                .id(payoutMethodId)
                .sellerId(sellerId)
                .type(PayoutMethodType.mvola)
                .verified(true)
                .accountEncrypted("encrypted")
                .build();
        when(idempotencyKeyService.getOrCreate(any(), any(), any())).thenReturn(idempotency);
        when(payoutMethods.findByIdAndSellerId(payoutMethodId, sellerId)).thenReturn(Optional.of(method));
        when(encryption.decrypt("encrypted")).thenReturn("0340000000");
        when(balances.initiatePayout(amount, sellerId)).thenReturn(balance("75", "25"));
        when(payouts.save(any(Payout.class))).thenAnswer(invocation -> {
            Payout payout = invocation.getArgument(0);
            if (payout.getId() == null) payout.setId(UUID.randomUUID());
            return payout;
        });
    }

    private SellerBalance balance(String available, String reserved) {
        SellerBalance balance = new SellerBalance(sellerId);
        balance.setAvailableAmount(new BigDecimal(available));
        balance.setReservedAmount(new BigDecimal(reserved));
        return balance;
    }

    private RequestPayout request() {
        return new RequestPayout(payoutMethodId, amount);
    }

    @Test
    void providerTimeoutKeepsFundsReservedAndLeavesPayoutProcessingForCallbackReconciliation() {
        when(mvola.execute(any(), anyString(), anyString(), anyString(), any())).thenThrow(new RuntimeException("timeout"));

        PayoutDto result = service.requestPayout(sellerId, idempotency.getIdempotencyKey(), request());

        assertEquals(PayoutStatus.processing, result.status());
        assertTrue(result.failureReason().contains("unknown"));
        assertEquals(IdempotencyKeyStatus.PROCESSING, idempotency.getStatus());
        verify(balances, never()).confirmPayout(any(), any(), any());
        verify(balances, never()).releasePayout(any(), any(), any());
        verify(balances).recordPayoutBalance(eq(sellerId), any(), eq(new BigDecimal("75")));
    }

    @Test
    void providerFailureReleasesReservedFundsExactlyOnceAndMarksIdempotencyFailed() {
        when(mvola.execute(any(), anyString(), anyString(), anyString(), any()))
                .thenReturn(new PayoutProvider.PayoutResult("FAILED", "ref", "rejected"));
        when(balances.releasePayout(any(), any(), any())).thenReturn(balance("100", "0"));

        PayoutDto result = service.requestPayout(sellerId, idempotency.getIdempotencyKey(), request());

        assertEquals(PayoutStatus.failed, result.status());
        assertEquals("rejected", result.failureReason());
        assertEquals(IdempotencyKeyStatus.FAILED, idempotency.getStatus());
        verify(balances).releasePayout(eq(sellerId), any(), eq(amount));
        verify(balances, never()).confirmPayout(any(), any(), any());
    }

    @Test
    void completedProviderResultSettlesReservedFundsAndMarksIdempotencyCompleted() {
        when(mvola.execute(any(), anyString(), anyString(), anyString(), any()))
                .thenReturn(new PayoutProvider.PayoutResult("COMPLETED", "ref", null));
        when(balances.confirmPayout(any(), any(), any())).thenReturn(balance("75", "0"));

        PayoutDto result = service.requestPayout(sellerId, idempotency.getIdempotencyKey(), request());

        assertEquals(PayoutStatus.completed, result.status());
        assertEquals(new BigDecimal("75"), result.newBalance());
        assertEquals(IdempotencyKeyStatus.COMPLETED, idempotency.getStatus());
        verify(balances).confirmPayout(eq(sellerId), any(), eq(amount));
        verify(balances, never()).releasePayout(any(), any(), any());
    }

    @Test
    void unknownProviderStatusKeepsFundsReservedWithoutFinalizingThePayout() {
        when(mvola.execute(any(), anyString(), anyString(), anyString(), any()))
                .thenReturn(new PayoutProvider.PayoutResult("PENDING", "ref", null));

        PayoutDto result = service.requestPayout(sellerId, idempotency.getIdempotencyKey(), request());

        assertEquals(PayoutStatus.processing, result.status());
        assertTrue(result.failureReason().contains("awaiting callback"));
        verify(balances, never()).confirmPayout(any(), any(), any());
        verify(balances, never()).releasePayout(any(), any(), any());
        verify(balances).recordPayoutBalance(eq(sellerId), any(), eq(new BigDecimal("75")));
    }
}
