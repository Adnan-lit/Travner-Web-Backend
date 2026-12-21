package org.adnan.travner.config;

import org.adnan.travner.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Signed-in callers are limited per account, so rotating X-Forwarded-For buys no new quota (B2).
 */
@ExtendWith(MockitoExtension.class)
class RateLimitingFilterTest {

    @Mock
    private RateLimiter rateLimiter;
    @Mock
    private ClientAddressResolver clientAddressResolver;

    private RateLimitingFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RateLimitingFilter(rateLimiter, clientAddressResolver);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void signedInRequestsAreKeyedByUser() throws Exception {
        signIn();
        when(rateLimiter.allowApi(anyString())).thenReturn(RateLimitDecision.permit());

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/posts"), new MockHttpServletResponse(), chain);

        verify(rateLimiter).allowApi("user:u1");
        assertNotNull(chain.getRequest());
    }

    @Test
    void anonymousRequestsAreKeyedByIp() throws Exception {
        when(clientAddressResolver.resolveClientIp(any())).thenReturn("203.0.113.7");
        when(rateLimiter.allowApi(anyString())).thenReturn(RateLimitDecision.permit());

        filter.doFilter(new MockHttpServletRequest("GET", "/api/posts"), new MockHttpServletResponse(),
                new MockFilterChain());

        verify(rateLimiter).allowApi("ip:203.0.113.7");
    }

    @Test
    void changingForwardedIpDoesNotGiveAUserANewBucket() throws Exception {
        signIn();
        lenient().when(clientAddressResolver.resolveClientIp(any())).thenReturn("198.51.100.1", "198.51.100.2");
        when(rateLimiter.allowApi(anyString())).thenReturn(RateLimitDecision.permit());

        for (String forwarded : List.of("198.51.100.1", "198.51.100.2")) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/posts");
            request.addHeader("X-Forwarded-For", forwarded);
            filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        }

        verify(rateLimiter, times(2)).allowApi("user:u1");
        verify(rateLimiter, never()).allowApi(startsWith("ip:"));
    }

    @Test
    void aiDailyCapRejectsWith429() throws Exception {
        signIn();
        when(rateLimiter.allowAi("user:u1")).thenReturn(RateLimitDecision.permit());
        when(rateLimiter.allowAiDaily("user:u1")).thenReturn(RateLimitDecision.rejected(3600));

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("POST", "/api/ai/chat"), response, chain);

        assertEquals(429, response.getStatus());
        assertEquals("3600", response.getHeader("Retry-After"));
        assertTrue(response.getContentAsString().contains("RATE_LIMITED"));
        assertNull(chain.getRequest());
    }

    @Test
    void aiPerMinuteDenialDoesNotSpendTheDailyQuota() throws Exception {
        signIn();
        when(rateLimiter.allowAi("user:u1")).thenReturn(RateLimitDecision.rejected(30));

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST", "/api/ai/chat"), response, new MockFilterChain());

        assertEquals(429, response.getStatus());
        assertEquals("30", response.getHeader("Retry-After"));
        verify(rateLimiter, never()).allowAiDaily(anyString());
    }

    @Test
    void aiModelListIsNotChargedToTheAiQuota() throws Exception {
        signIn();
        when(rateLimiter.allowApi("user:u1")).thenReturn(RateLimitDecision.permit());

        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/ai/models"), new MockHttpServletResponse(), chain);

        assertNotNull(chain.getRequest());
        verify(rateLimiter, never()).allowAi(anyString());
        verify(rateLimiter, never()).allowAiDaily(anyString());
    }

    private static void signIn() {
        UserPrincipal alice = new UserPrincipal("u1", "alice", null, "alice@example.com", List.of("USER"), true);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(alice, "token", List.of()));
    }
}
