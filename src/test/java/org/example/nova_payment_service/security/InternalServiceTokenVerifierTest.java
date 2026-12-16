package org.example.nova_payment_service.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InternalServiceTokenVerifierTest {
    @Test
    void failsClosedWhenInternalTokenIsNotConfigured() {
        InternalServiceTokenVerifier verifier = new InternalServiceTokenVerifier("");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> verifier.requireValid("any-token")
        );

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    void rejectsMissingOrMismatchedToken() {
        InternalServiceTokenVerifier verifier = new InternalServiceTokenVerifier("configured-token");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> verifier.requireValid(null)
        );

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
    }

    @Test
    void acceptsMatchingInternalToken() {
        new InternalServiceTokenVerifier("configured-token").requireValid("configured-token");
    }
}
