package com.carecode.core.http;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/**
 * 외부 호스트별 서킷브레이커.
 *
 * <p>외부 API 가 죽으면 호출마다 타임아웃(최대 30초)까지 요청 스레드가 묶인다. 동기화 배치나
 * 카카오 로그인이 몰리면 톰캣 스레드가 전부 그 대기에 잡혀 우리 서비스까지 멈춘다. 실패가 쌓이면
 * 회로를 열어 한동안은 기다리지 않고 바로 실패시키고, 잠시 뒤 몇 건만 흘려 회복을 확인한다.
 *
 * <p>호스트 단위로 나눈다. 공공데이터 포털 하나가 죽었다고 카카오 로그인까지 막히면 안 된다.
 *
 * <p>실패로 세는 것은 연결·타임아웃 오류와 5xx 다. 4xx 는 우리 요청이 잘못된 것이라 상대가 건강하다는 뜻이다.
 * 회로가 열려 있으면 {@link CircuitOpenException}(IOException)을 던진다 — RestTemplate 이
 * ResourceAccessException 으로 감싸므로 호출부의 기존 예외 처리가 그대로 동작한다.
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
