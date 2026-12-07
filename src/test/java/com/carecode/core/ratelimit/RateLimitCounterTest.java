package com.carecode.core.ratelimit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("RateLimitCounter - 원자적 카운터")
class RateLimitCounterTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RateLimitCounter counter = new RateLimitCounter(redis);

    @Test
    @DisplayName("증가와 만료를 스크립트 한 번으로 처리하고 남은 시간을 돌려준다")
    void hitsInOneScript() {
        when(redis.execute(any(RedisScript.class), eq(List.of("k")), eq("60000"))).thenReturn(List.of(3L, 41_200L));

        RateLimitCounter.Usage usage = counter.hit("k", Duration.ofMinutes(1)).orElseThrow();

        assertThat(usage.count()).isEqualTo(3);
        assertThat(usage.exceeds(2)).isTrue();
        assertThat(usage.retryAfterSeconds()).isEqualTo(42);
    }

    @Test
    @DisplayName("스크립트는 만료가 빠진 키에도 만료를 다시 건다 — 영구 차단 키가 남지 않는다")
    void scriptRepairsMissingExpiry() throws Exception {
        var field = RateLimitCounter.class.getDeclaredField("HIT_SCRIPT");
        field.setAccessible(true);
        String lua = ((RedisScript<?>) field.get(null)).getScriptAsString();

        assertThat(lua).contains("PTTL").contains("if ttl < 0 then").contains("PEXPIRE");
    }

    @Test
    @DisplayName("Redis 가 죽으면 빈 값 — 호출부는 통과시킨다")
    void failsOpen() {
        when(redis.execute(any(RedisScript.class), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertThat(counter.hit("k", Duration.ofMinutes(1))).isEmpty();
    }

    @Test
    @DisplayName("남은 시간이 1초 미만이어도 Retry-After 는 최소 1초")
    void retryAfterIsAtLeastOneSecond() {
        assertThat(new RateLimitCounter.Usage(5, Duration.ZERO).retryAfterSeconds()).isEqualTo(1);
    }
}
