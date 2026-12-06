package com.carecode.core.ratelimit;

import com.carecode.core.ratelimit.RateLimitCounter;
import com.carecode.core.ratelimit.RateLimitCounter.Usage;
import com.carecode.core.security.audit.SecurityAuditLogger;
import com.carecode.core.util.ClientIpResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 전 구간 기본 rate limit 인터셉터.
 *
 * <p>카운터(증가·만료의 원자성, Redis 장애 시 빈 값)는 RateLimitCounterTest 가 고정한다. 여기서는
 * 어떤 키·한도로 세는지, 넘으면 어떻게 응답하는지를 본다.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("RateLimitInterceptor - 기본 제한")
class RateLimitInterceptorTest {

    @Mock private RateLimitCounter counter;
    @Mock private SecurityAuditLogger auditLogger;

    private RateLimitInterceptor interceptor;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        interceptor = new RateLimitInterceptor(counter,
                new ClientIpResolver(false, new io.micrometer.core.instrument.simple.SimpleMeterRegistry()), auditLogger);
        response = new MockHttpServletResponse();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static Optional<Usage> usage(long count) {
        return Optional.of(new Usage(count, Duration.ofSeconds(42)));
    }

    private MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr("203.0.113.10");
        return request;
    }

    private void login(String email) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        email, null, List.of(new SimpleGrantedAuthority("ROLE_PARENT"))));
    }

    @Test
    @DisplayName("한도 안이면 통과하고 남은 한도를 헤더로 알려준다")
    void allowsWithinLimit() throws Exception {
        when(counter.hit(anyString(), any())).thenReturn(usage(1));

        assertThat(interceptor.preHandle(request("/community/posts"), response, new Object())).isTrue();
        assertThat(response.getHeader("X-RateLimit-Limit")).isEqualTo("120");
        assertThat(response.getHeader("X-RateLimit-Remaining")).isEqualTo("119");
    }

    @Test
    @DisplayName("한도를 넘으면 429 와 Retry-After 로 끊는다")
    void blocksOverLimit() throws Exception {
        when(counter.hit(anyString(), any())).thenReturn(usage(9_999));

        assertThat(interceptor.preHandle(request("/community/posts"), response, new Object())).isFalse();
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("42");
        assertThat(response.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");
    }

    @Test
    @DisplayName("한도를 처음 넘는 순간만 감사 기록을 남긴다")
    void auditsOnlyFirstOverflow() throws Exception {
        when(counter.hit(anyString(), any())).thenReturn(usage(121), usage(122));

        interceptor.preHandle(request("/community/posts"), response, new Object());
        interceptor.preHandle(request("/community/posts"), new MockHttpServletResponse(), new Object());

        verify(auditLogger, times(1)).record(eq(SecurityAuditLogger.Event.RATE_LIMITED), any());
    }

    @Test
    @DisplayName("카운터를 못 읽으면(Redis 장애) 통과시킨다")
    void failsOpenWhenCounterUnavailable() throws Exception {
        when(counter.hit(anyString(), any())).thenReturn(Optional.empty());

        assertThat(interceptor.preHandle(request("/community/posts"), response, new Object())).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        verify(auditLogger, never()).record(any(), any());
    }

    @Test
    @DisplayName("로그인·가입 경로는 로그인 상태여도 IP 기준 낮은 한도를 적용한다")
    void sensitiveEndpointsUseIpKeyAndLowLimit() throws Exception {
        login("member@example.com");
        when(counter.hit(startsWith("ratelimit:ip:"), any())).thenReturn(usage(1));

        assertThat(interceptor.preHandle(request("/auth/login"), response, new Object())).isTrue();
        assertThat(response.getHeader("X-RateLimit-Limit")).isEqualTo("30");
    }

    @Test
    @DisplayName("인증 요청은 계정 기준으로 센다")
    void authenticatedRequestsUseUserKey() throws Exception {
        login("member@example.com");
        when(counter.hit(eq("ratelimit:user:member@example.com"), eq(Duration.ofMinutes(1)))).thenReturn(usage(1));

        assertThat(interceptor.preHandle(request("/community/posts"), response, new Object())).isTrue();
        assertThat(response.getHeader("X-RateLimit-Limit")).isEqualTo("300");
    }

    @Test
    @DisplayName("미인증 요청은 IP 기준으로 센다")
    void anonymousRequestsUseIpKey() throws Exception {
        when(counter.hit(eq("ratelimit:ip:203.0.113.10"), any())).thenReturn(usage(1));

        assertThat(interceptor.preHandle(request("/community/posts"), response, new Object())).isTrue();
        assertThat(response.getHeader("X-RateLimit-Limit")).isEqualTo("120");
    }
}
