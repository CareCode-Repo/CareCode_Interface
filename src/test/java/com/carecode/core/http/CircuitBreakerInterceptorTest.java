package com.carecode.core.http;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.net.URI;
import java.net.SocketTimeoutException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("CircuitBreakerInterceptor - 외부 호출 장애 격리")
class CircuitBreakerInterceptorTest {

    private final CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
            .slidingWindowSize(4).minimumNumberOfCalls(4).failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofMinutes(1)).build());
    private final CircuitBreakerInterceptor interceptor = new CircuitBreakerInterceptor(registry);
    private final ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);

    private static MockClientHttpRequest request(String url) {
        return new MockClientHttpRequest(HttpMethod.GET, URI.create(url));
    }

    @Test
    @DisplayName("타임아웃·5xx 가 쌓이면 회로를 열고, 그 뒤로는 호출하지 않고 바로 실패한다")
    void opensAfterFailures() throws Exception {
        when(execution.execute(any(), any()))
                .thenThrow(new SocketTimeoutException("read timed out"))
                .thenThrow(new SocketTimeoutException("read timed out"))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.BAD_GATEWAY))
                .thenReturn(new MockClientHttpResponse(new byte[0], HttpStatus.SERVICE_UNAVAILABLE));

        for (int i = 0; i < 4; i++) {
            try {
                interceptor.intercept(request("https://api.slow.example/x"), new byte[0], execution);
            } catch (IOException ignored) {
                // 앞의 두 번은 타임아웃
            }
        }

        assertThat(registry.circuitBreaker("http:api.slow.example").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        ClientHttpRequestExecution untouched = mock(ClientHttpRequestExecution.class);
        assertThatThrownBy(() -> interceptor.intercept(request("https://api.slow.example/x"), new byte[0], untouched))
                .isInstanceOf(CircuitBreakerInterceptor.CircuitOpenException.class);
        verify(untouched, never()).execute(any(), any());
    }

    @Test
    @DisplayName("4xx 는 상대 장애가 아니므로 회로를 열지 않는다")
    void clientErrorsDoNotCount() throws Exception {
        when(execution.execute(any(), any())).thenAnswer(inv -> new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        for (int i = 0; i < 6; i++) {
            interceptor.intercept(request("https://api.ok.example/x"), new byte[0], execution);
        }

        assertThat(registry.circuitBreaker("http:api.ok.example").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("호스트마다 회로가 따로다 — 한 API 장애가 다른 API 를 막지 않는다")
    void isolatedPerHost() {
        registry.circuitBreaker("http:api.down.example").transitionToOpenState();

        assertThat(registry.circuitBreaker("http:kauth.kakao.com").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
