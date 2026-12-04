package com.carecode.core.ratelimit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * 고정 창(fixed window) 요청 카운터. 전 구간 제한(RateLimitInterceptor)과 엔드포인트별 제한
 * (RateLimitingAspect)이 같은 카운터를 쓴다.
 *
 * <p>증가와 만료 설정을 Lua 스크립트 하나로 원자적으로 한다. 예전 두 구현은 각자
 * {@code INCR} 뒤에 따로 {@code EXPIRE} 를 불렀다. 그 사이에 연결이 끊기거나 EXPIRE 만 실패하면
 * 만료 없는 키가 남아 그 사용자·IP 가 <b>영구히</b> 429 를 받았다. 스크립트는 만료가 빠진 키를
 * 발견하면 다시 걸어 그런 키도 스스로 회복시킨다.
 *
 * <p>Redis 장애는 요청 실패로 번지지 않는다(fail-open). 카운터를 못 읽으면 빈 값을 돌려주고,
 * 호출부는 제한 없이 통과시킨다.
 */
@Slf4j
@Component
public class RateLimitCounter {

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final RedisScript<List> HIT_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl < 0 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
              ttl = tonumber(ARGV[1])
            end
            return {count, ttl}
            """, List.class);

    private final StringRedisTemplate redisTemplate;

    public RateLimitCounter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /** 이번 창에서 몇 번째 요청인지와 창이 끝날 때까지 남은 시간. */
    public record Usage(long count, Duration resetIn) {
        public boolean exceeds(long limit) {
            return count > limit;
        }

        /** Retry-After 에 쓸 초. 0 이 되지 않게 올림한다. */
        public long retryAfterSeconds() {
            return Math.max(1, (resetIn.toMillis() + 999) / 1000);
        }
    }

    /** 카운터를 하나 올린다. Redis 를 쓸 수 없으면 빈 값(호출부는 통과시킨다). */
    public Optional<Usage> hit(String key, Duration window) {
        try {
            List<?> result = redisTemplate.execute(HIT_SCRIPT, List.of(key), String.valueOf(window.toMillis()));
            if (result == null || result.size() < 2) {
                return Optional.empty();
            }
            long count = ((Number) result.get(0)).longValue();
            long ttlMillis = ((Number) result.get(1)).longValue();
            return Optional.of(new Usage(count, Duration.ofMillis(Math.max(0, ttlMillis))));
        } catch (RuntimeException e) {
            // 어떤 실패든 통과시킨다. 연결 실패만 잡으면 직렬화·NPE 같은 실패가 500 이 되어
            // 로그인·가입이 한꺼번에 멈춘다(#87).
            log.error("Rate limit 카운터 조회 실패 - 제한을 건너뜁니다. key={}", key, e);
            return Optional.empty();
        }
    }

    /** 카운터 키에 쓸 로그인 식별자. 비로그인이면 null. 두 제한기가 같은 기준으로 센다. */
    public static String currentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return null;
        }
        String name = authentication.getName();
        return (name == null || name.isBlank() || "anonymousUser".equals(name)) ? null : name;
    }
}
