package org.example.nova_payment_service.service;

import org.example.nova_payment_service.dto.PayoutMethodType;
import org.example.nova_payment_service.dto.PayoutStatus;
import org.example.nova_payment_service.entity.Payout;
import org.example.nova_payment_service.repository.IdempotencyKeyRepository;
import org.example.nova_payment_service.repository.PayoutMethodRepository;
import org.example.nova_payment_service.repository.PayoutRepository;
import org.example.nova_payment_service.repository.SellerBalanceHistoryRepository;
import org.example.nova_payment_service.provider.MvolaPayoutProvider;
import org.example.nova_payment_service.provider.OrangeMoneyPayoutProvider;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PayoutCallbackRiskTest {
    private final PayoutRepository payouts = mock(PayoutRepository.class);
    private final SellerBalanceService balances = mock(SellerBalanceService.class);
    private final IdempotencyKeyRepository idempotency = mock(IdempotencyKeyRepository.class);
    private final PayoutService service = new PayoutService(
            payouts,
            mock(SellerBalanceHistoryRepository.class),
            idempotency,
            mock(IdempotencyKeyService.class),
            mock(PayoutMethodRepository.class),
            balances,
            mock(AccountEncryptionService.class),
            mock(MvolaPayoutProvider.class),
            mock(OrangeMoneyPayoutProvider.class)
    );

    private Payout payout(PayoutStatus status, BigDecimal amount) {
        return Payout.builder()
                .id(UUID.randomUUID())
                .sellerId(UUID.randomUUID())
                .amount(amount)
                .method(PayoutMethodType.mvola)
                .status(status)
                .build();
    }

    @Test
    void duplicateFinalPayoutCallbackDoesNotSettleOrReleaseTwice() {
        Payout completed = payout(PayoutStatus.completed, BigDecimal.TEN);
        when(payouts.findByIdForUpdate(completed.getId())).thenReturn(Optional.of(completed));

        service.handleMockPayoutCallback(completed.getId(), "MVOLA", "COMPLETED", BigDecimal.TEN, null);

        verify(balances, never()).confirmPayout(any(), any(), any());
        verify(balances, never()).releasePayout(any(), any(), any());
        verify(payouts, never()).save(any());
    }

    @Test
    void callbackRejectsAmountOrProviderMismatchBeforeTouchingBalance() {
        Payout processing = payout(PayoutStatus.processing, BigDecimal.TEN);
        when(payouts.findByIdForUpdate(processing.getId())).thenReturn(Optional.of(processing));

        assertThrows(IllegalArgumentException.class, () -> service.handleMockPayoutCallback(
                processing.getId(), "MVOLA", "COMPLETED", BigDecimal.ONE, null));
        assertThrows(IllegalArgumentException.class, () -> service.handleMockPayoutCallback(
                processing.getId(), "ORANGE_MONEY", "COMPLETED", BigDecimal.TEN, null));

        verify(balances, never()).confirmPayout(any(), any(), any());
        verify(balances, never()).releasePayout(any(), any(), any());
    }

    @Test
    void failedCallbackReleasesReservedFundsOnce() {
        Payout processing = payout(PayoutStatus.processing, BigDecimal.TEN);
        when(payouts.findByIdForUpdate(processing.getId())).thenReturn(Optional.of(processing));
        when(idempotency.findByPayoutId(processing.getId()))
                .thenReturn(Optional.of(new org.example.nova_payment_service.entity.IdempotencyKey()));

        service.handleMockPayoutCallback(processing.getId(), "MVOLA", "FAILED", BigDecimal.TEN, "rejected");

        verify(balances).releasePayout(processing.getSellerId(), processing.getId(), BigDecimal.TEN);
        verify(balances, never()).confirmPayout(any(), any(), any());
        verify(payouts).save(processing);
    }
}
