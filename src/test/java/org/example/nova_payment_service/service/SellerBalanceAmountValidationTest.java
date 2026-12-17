package org.example.nova_payment_service.service;

import org.example.nova_payment_service.exception.BalanceException;
import org.example.nova_payment_service.repository.SellerBalanceHistoryRepository;
import org.example.nova_payment_service.repository.SellerBalanceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class SellerBalanceAmountValidationTest {
    private final SellerBalanceRepository repository = mock(SellerBalanceRepository.class);
    private final SellerBalanceHistoryRepository history = mock(SellerBalanceHistoryRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SellerBalanceService service = new SellerBalanceService(repository, history, jdbc);
    private final UUID sellerId = UUID.randomUUID();

    @Test
    void confirmPayoutRejectsNullZeroAndNegativeAmountsBeforeLockingTheBalance() {
        for (BigDecimal amount : new BigDecimal[]{null, BigDecimal.ZERO, new BigDecimal("-1")}) {
            assertThrows(BalanceException.class,
                    () -> service.confirmPayout(sellerId, UUID.randomUUID(), amount));
        }
        verifyNoInteractions(repository, history);
    }

    @Test
    void releasePayoutRejectsNullZeroAndNegativeAmountsBeforeLockingTheBalance() {
        for (BigDecimal amount : new BigDecimal[]{null, BigDecimal.ZERO, new BigDecimal("-0.0001")}) {
            assertThrows(BalanceException.class,
                    () -> service.releasePayout(sellerId, UUID.randomUUID(), amount));
        }
        verifyNoInteractions(repository, history);
    }
}
