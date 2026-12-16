package org.example.nova_payment_service.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class GatewayServiceAuthFilterTest {
    private static final String TOKEN = "payment-gateway-test-token-with-more-than-32-bytes";

    @Test
    void skipsProbesAndProviderWebhookPaths() throws Exception {
        GatewayServiceAuthFilter filter = new GatewayServiceAuthFilter(TOKEN);
        String[] publicPaths = {
                "/health",
                "/ready",
                "/actuator/health",
                "/api/webhooks/stripe",
                "/webhooks/stripe",
                "/webhooks/mvola/token",
                "/internal/webhooks/mock-payout",
                "/api/internal/webhooks/mock-payout"
        };
        for (String path : publicPaths) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter.doFilter(request, response, chain);

            verify(chain).doFilter(request, response);
            assertEquals(200, response.getStatus());
        }
    }

    @Test
    void failsClosedForMissingConfigurationAndInvalidTokens() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/buyer/payment-methods");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        new GatewayServiceAuthFilter("short").doFilter(request, response, chain);
        assertEquals(503, response.getStatus());
        verify(chain, never()).doFilter(request, response);

        GatewayServiceAuthFilter filter = new GatewayServiceAuthFilter(TOKEN);
        for (String header : new String[]{null, "incorrect", TOKEN + "x"}) {
            MockHttpServletRequest candidate = new MockHttpServletRequest("GET", "/api/buyer/payment-methods");
            if (header != null) candidate.addHeader("x-internal-service-token", header);
            MockHttpServletResponse candidateResponse = new MockHttpServletResponse();
            FilterChain candidateChain = mock(FilterChain.class);

            filter.doFilter(candidate, candidateResponse, candidateChain);

            assertEquals(401, candidateResponse.getStatus());
            verify(candidateChain, never()).doFilter(candidate, candidateResponse);
        }
    }

    @Test
    void acceptsTheConfiguredGatewayToken() throws Exception {
        GatewayServiceAuthFilter filter = new GatewayServiceAuthFilter(TOKEN);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/buyer/payment-methods");
        request.addHeader("x-internal-service-token", TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        verify(chain).doFilter(request, response);
    }
}
