package com.carecode.core.http;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * 외부 호스트별 서킷브레이커. 외부 API 장애 시 요청 스레드가 타임아웃까지 묶여 톰캣 스레드가 고갈되는 것을 막는다.
 * 호스트 단위로 나눠 한 API 장애가 다른 API(예: 카카오 로그인)를 막지 않게 한다.
 *
 * <p>실패로 세는 것은 연결·타임아웃 오류와 5xx 뿐이다(4xx 는 상대가 건강하다는 뜻). 회로가 열리면
 * {@link CircuitOpenException}(IOException)을 던지며, RestTemplate 이 ResourceAccessException 으로 감싸 기존 예외 처리가 그대로 동작한다.
 */
public class CircuitBreakerInterceptor implements ClientHttpRequestInterceptor {

    private final CircuitBreakerRegistry registry;

    public CircuitBreakerInterceptor(CircuitBreakerRegistry registry) {
        this.registry = registry;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String host = request.getURI().getHost() == null ? "unknown" : request.getURI().getHost();
        CircuitBreaker breaker = registry.circuitBreaker("http:" + host);
        if (!breaker.tryAcquirePermission()) {
            throw new CircuitOpenException(host);
        }

        long start = breaker.getCurrentTimestamp();
        try {
            ClientHttpResponse response = execution.execute(request, body);
            long elapsed = breaker.getCurrentTimestamp() - start;
            if (response.getStatusCode().is5xxServerError()) {
                breaker.onError(elapsed, breaker.getTimestampUnit(),
                        new IOException("server error " + response.getStatusCode().value() + " from " + host));
            } else {
                breaker.onSuccess(elapsed, breaker.getTimestampUnit());
            }
            return response;
        } catch (IOException | RuntimeException e) {
            breaker.onError(breaker.getCurrentTimestamp() - start, breaker.getTimestampUnit(), e);
            throw e;
        }
    }

    /** 회로가 열려 호출하지 않았다. */
    public static class CircuitOpenException extends IOException {
        public CircuitOpenException(String host) {
            super("외부 호출 차단 중(서킷 열림): " + host);
        }
    }
}
