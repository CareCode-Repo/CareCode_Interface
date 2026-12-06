package com.carecode.core.ops.sync;

import com.carecode.core.config.CacheNames;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 동기화가 끝나면 그 데이터를 담은 캐시를 비운다.
 *
 * <p>예전에는 정책 동기화가 행 하나를 저장할 때마다 정책 캐시 전체를 비웠다. 수천 행이면 Redis 에
 * 수천 번 전체 삭제가 나갔고, 그 사이 캐시는 계속 비어 있었다. 작업 단위로 한 번만 비운다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PublicDataCacheEvictor {

    private final ObjectProvider<CacheManager> cacheManager;

    public void evictFor(SyncJob job) {
        List<String> names = cachesOf(job);
        if (names.isEmpty()) {
            return;
        }
        cacheManager.ifAvailable(manager -> names.forEach(name -> {
            Cache cache = manager.getCache(name);
            if (cache == null) {
                return;
            }
            try {
                cache.clear();
            } catch (RuntimeException e) {
                // 캐시를 못 비워도 TTL 이 지나면 새 값이 보인다. 동기화 결과까지 실패로 만들지 않는다.
                log.warn("동기화 후 캐시 비우기 실패 - job={}, cache={}", job.getCode(), name, e);
            }
        }));
    }

    private static List<String> cachesOf(SyncJob job) {
        return switch (job) {
            case CHILDCARE_FACILITIES, KINDERGARTENS, FACILITY_GEOCODING ->
                    List.of(CacheNames.CARE_FACILITY, CacheNames.FACILITY_LISTS, CacheNames.STATISTICS);
            case GOVERNMENT_BENEFITS ->
                    List.of(CacheNames.POLICY, CacheNames.POLICY_LISTS, CacheNames.STATISTICS);
            default -> List.of();
        };
    }
}
