package com.carecode.core.counter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * 조회수를 Redis 에 모았다가 주기적으로 DB 에 한꺼번에 더한다(write-behind).
 *
 * <p>예전에는 상세를 열 때마다 해당 행에 {@code UPDATE ... SET VIEW_COUNT = VIEW_COUNT + 1} 이 나갔다.
 * 인기 글 하나에 조회가 몰리면 같은 행의 잠금을 두고 요청이 줄을 섰고, 읽기 요청이 매번 쓰기 트랜잭션이 됐다.
 * 지금은 Redis {@code HINCRBY} 한 번이고, DB 에는 1분에 한 번 id 별 합계만 더한다.
 *
 * <p>Redis 를 쓸 수 없으면 빈 값을 돌려주고, 호출부가 예전처럼 DB 를 바로 갱신한다(fail-open).
 * 모은 값은 Redis 에 남아 있으므로 앱이 재시작돼도 잃지 않는다. DB 반영이 실패하면 다시 돌려놓는다.
 * 비우기는 Lua 스크립트로 읽기와 삭제를 한 번에 해서, 여러 인스턴스가 동시에 비워도 같은 값을 두 번 더하지 않는다.
 */
@Slf4j
@Component
public class ViewCountBuffer {

    private static final String PREFIX = "viewcount:";

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final RedisScript<List> DRAIN_SCRIPT = new DefaultRedisScript<>("""
            local entries = redis.call('HGETALL', KEYS[1])
            redis.call('DEL', KEYS[1])
            return entries
            """, List.class);

    private final StringRedisTemplate redisTemplate;
    private final List<ViewCountSink> sinks;

    public ViewCountBuffer(StringRedisTemplate redisTemplate, List<ViewCountSink> sinks) {
        this.redisTemplate = redisTemplate;
        this.sinks = sinks;
    }

    /** 조회 한 번을 모은다. 아직 DB 에 반영되지 않은 이 대상의 조회 수를 돌려준다. Redis 를 못 쓰면 빈 값. */
    public OptionalLong increment(String type, long id) {
        try {
            Long pending = redisTemplate.opsForHash().increment(PREFIX + type, String.valueOf(id), 1);
            return pending == null ? OptionalLong.empty() : OptionalLong.of(pending);
        } catch (RuntimeException e) {
            log.warn("조회수 버퍼 기록 실패 - DB 에 바로 반영합니다. type={}, id={}", type, id, e);
            return OptionalLong.empty();
        }
    }

    /** 모아 둔 조회수를 DB 에 반영한다. 대상마다 독립적으로 처리해 한쪽 실패가 다른 쪽을 막지 않는다. */
    @Scheduled(fixedDelayString = "${app.view-count.flush-millis:60000}")
    public void flush() {
        for (ViewCountSink sink : sinks) {
            Map<Long, Long> deltas = drain(sink.type());
            if (deltas.isEmpty()) {
                continue;
            }
            try {
                sink.apply(deltas);
            } catch (RuntimeException e) {
                log.error("조회수 DB 반영 실패 - 버퍼로 되돌립니다. type={}, 대상 {}건", sink.type(), deltas.size(), e);
                restore(sink.type(), deltas);
            }
        }
    }

    private Map<Long, Long> drain(String type) {
        try {
            List<?> entries = redisTemplate.execute(DRAIN_SCRIPT, List.of(PREFIX + type));
            Map<Long, Long> deltas = new HashMap<>();
            if (entries == null) {
                return deltas;
            }
            for (int i = 0; i + 1 < entries.size(); i += 2) {
                deltas.put(Long.parseLong(String.valueOf(entries.get(i))),
                        Long.parseLong(String.valueOf(entries.get(i + 1))));
            }
            return deltas;
        } catch (RuntimeException e) {
            log.warn("조회수 버퍼 읽기 실패 - 다음 주기에 다시 시도합니다. type={}", type, e);
            return Map.of();
        }
    }

    private void restore(String type, Map<Long, Long> deltas) {
        try {
            deltas.forEach((id, delta) ->
                    redisTemplate.opsForHash().increment(PREFIX + type, String.valueOf(id), delta));
        } catch (RuntimeException e) {
            log.error("조회수 버퍼 복구 실패 - 이번 주기의 조회수를 잃었습니다. type={}, {}", type, deltas, e);
        }
    }
}
