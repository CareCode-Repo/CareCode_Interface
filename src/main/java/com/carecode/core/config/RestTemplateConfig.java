package com.carecode.core.config;

import com.carecode.core.http.CircuitBreakerInterceptor;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

/**
 * 외부 HTTP 호출용 RestTemplate (카카오 로그인·지오코딩, 공공데이터 동기화, 운영 알림 웹훅).
 *
 * <p>커넥션 풀(전체 50, 호스트당 10)로 외부 API 가 느려져도 연결이 무한히 늘지 않게 한다.
 * 재시도는 멱등 요청만 1회이며 POST(카카오 토큰 교환 등)는 다시 보내지 않는다. Retry-After 는
 * 최대 {@value #MAX_RETRY_WAIT_SECONDS}초로 잘라 요청 스레드가 오래 잠들지 않게 한다. 서킷브레이커는 {@link CircuitBreakerInterceptor} 참고.
 */
@Slf4j
@Configuration
public class RestTemplateConfig {

    static final long MAX_RETRY_WAIT_SECONDS = 5;

    @Bean(destroyMethod = "close")
    public CloseableHttpClient externalHttpClient(
            @Value("${app.http.max-connections:50}") int maxConnections,
            @Value("${app.http.max-connections-per-route:10}") int maxPerRoute,
            @Value("${app.http.connect-timeout:5s}") Duration connectTimeout,
            @Value("${app.http.response-timeout:30s}") Duration responseTimeout) {

        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(maxConnections)
                .setMaxConnPerRoute(maxPerRoute)
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.of(connectTimeout))
                        .setSocketTimeout(Timeout.of(responseTimeout))
                        // 상대가 조용히 끊은 연결을 재사용하다 실패하지 않도록, 잠깐 쉰 연결은 쓰기 전에 확인한다.
                        .setValidateAfterInactivity(TimeValue.ofSeconds(10))
                        .setTimeToLive(TimeValue.ofMinutes(5))
                        .build())
                .build();

        return HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(RequestConfig.custom()
                        .setConnectionRequestTimeout(Timeout.ofSeconds(5))
                        .setResponseTimeout(Timeout.of(responseTimeout))
                        .build())
                .setRetryStrategy(new CappedRetryStrategy())
                .evictExpiredConnections()
                .evictIdleConnections(TimeValue.ofSeconds(30))
                .setUserAgent("CareCode/1.0")
                .build();
    }

    @Bean
    public CircuitBreakerRegistry externalCircuitBreakerRegistry(MeterRegistry meterRegistry) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .build();
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(config);
        // resilience4j_circuitbreaker_state{name="http:<host>"} 등으로 /actuator/prometheus 에 나온다.
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meterRegistry);
        registry.getEventPublisher().onEntryAdded(added -> added.getAddedEntry().getEventPublisher()
                .onStateTransition(event -> log.warn("외부 호출 서킷 상태 변경 - {} : {}",
                        event.getCircuitBreakerName(), event.getStateTransition())));
        return registry;
    }

    @Bean
    public RestTemplate restTemplate(CloseableHttpClient externalHttpClient, CircuitBreakerRegistry externalCircuitBreakerRegistry) {
        RestTemplate restTemplate = new RestTemplate(new HttpComponentsClientHttpRequestFactory(externalHttpClient));
        restTemplate.getInterceptors().add(new CircuitBreakerInterceptor(externalCircuitBreakerRegistry));
        return restTemplate;
    }

    /** 기본 재시도 정책(멱등 요청만, 연결 거부·DNS 실패는 제외)에 대기 상한만 더한다. */
    static class CappedRetryStrategy extends DefaultHttpRequestRetryStrategy {
        CappedRetryStrategy() {
            super(1, TimeValue.ofSeconds(1));
        }

        @Override
        public TimeValue getRetryInterval(HttpResponse response, int execCount, HttpContext context) {
            TimeValue interval = super.getRetryInterval(response, execCount, context);
            return interval.compareTo(TimeValue.ofSeconds(MAX_RETRY_WAIT_SECONDS)) > 0
                    ? TimeValue.ofSeconds(MAX_RETRY_WAIT_SECONDS)
                    : interval;
        }
    }
}
