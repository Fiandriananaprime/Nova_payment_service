package org.example.nova_payment_service.service;

import org.example.nova_payment_service.entity.SellerBalance;
import org.example.nova_payment_service.entity.SellerBalanceHistory;
import org.example.nova_payment_service.exception.BalanceException;
import org.example.nova_payment_service.exception.BalanceNotFound;
import org.example.nova_payment_service.repository.SellerBalanceHistoryRepository;
import org.example.nova_payment_service.repository.SellerBalanceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SellerBalanceServiceTest {
    private final SellerBalanceRepository repository = mock(SellerBalanceRepository.class);
    private final SellerBalanceHistoryRepository historyRepository = mock(SellerBalanceHistoryRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SellerBalanceService service = new SellerBalanceService(repository, historyRepository, jdbc);
    private final UUID sellerId = UUID.randomUUID();

    private SellerBalance balance(String available, String reserved) {
        SellerBalance balance = new SellerBalance(sellerId);
        balance.setAvailableAmount(new BigDecimal(available));
        balance.setReservedAmount(new BigDecimal(reserved));
        return balance;
    }

    @Test
    void payoutReservationUsesPessimisticLockAndMovesAvailableToReserved() {
        SellerBalance balance = balance("100", "10");
        when(repository.findBySellerIdForUpdate(sellerId)).thenReturn(Optional.of(balance));
        when(repository.save(any(SellerBalance.class))).thenAnswer(invocation -> invocation.getArgument(0));

        SellerBalance result = service.initiatePayout(new BigDecimal("40"), sellerId);

        assertEquals(new BigDecimal("60"), result.getAvailableAmount());
        assertEquals(new BigDecimal("50"), result.getReservedAmount());
        verify(repository).findBySellerIdForUpdate(sellerId);
        verify(repository, never()).findBySellerId(sellerId);
    }

    @Test
    void payoutReservationRejectsInsufficientFundsAndMissingBalance() {
        when(repository.findBySellerIdForUpdate(sellerId)).thenReturn(Optional.of(balance("10", "0")));
        assertThrows(BalanceException.class, () -> service.initiatePayout(new BigDecimal("11"), sellerId));
        verify(repository, never()).save(any());

        when(repository.findBySellerIdForUpdate(sellerId)).thenReturn(Optional.empty());
        assertThrows(BalanceNotFound.class, () -> service.initiatePayout(new BigDecimal("1"), sellerId));
    }

    @Test
    void confirmAndReleasePayoutUseLockedBalanceAndRecordHistory() {
        SellerBalance balance = balance("60", "40");
        when(repository.findBySellerIdForUpdate(sellerId)).thenReturn(Optional.of(balance));
        when(repository.save(any(SellerBalance.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.confirmPayout(sellerId, UUID.randomUUID(), new BigDecimal("25"));
        assertEquals(new BigDecimal("15"), balance.getReservedAmount());
        verify(historyRepository).save(any(SellerBalanceHistory.class));

        service.releasePayout(sellerId, UUID.randomUUID(), new BigDecimal("10"));
        assertEquals(new BigDecimal("5"), balance.getReservedAmount());
        assertEquals(new BigDecimal("70"), balance.getAvailableAmount());

        assertThrows(BalanceException.class,
                () -> service.confirmPayout(sellerId, UUID.randomUUID(), new BigDecimal("100")));
    }

    @Test
    void createSellerBalanceIsIdempotent() {
        SellerBalance existing = balance("5", "0");
        when(repository.findBySellerId(sellerId)).thenReturn(Optional.of(existing));
        assertEquals(existing, service.createSellerBalance(sellerId));
        verify(repository, never()).save(any());
    }
}
