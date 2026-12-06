package com.carecode.batch;

import com.carecode.core.ops.sync.SyncRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 주기적인 데이터 정리. */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.scheduler.batch.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class DataCleanupScheduler {

    private final SyncRunRepository syncRunRepository;

    /**
     * 주기 작업 실행 이력 정리. 매일 새벽 4시 10분.
     * 운영 판단에 쓰는 기록이라 90일이면 충분하다. 그냥 두면 하루 10여 건씩 무한히 쌓인다.
     */
    @Scheduled(cron = "${app.scheduler.sync-run-cleanup.cron:0 10 4 * * *}", zone = "Asia/Seoul")
    @SchedulerLock(name = "DataCleanupScheduler.cleanupOldSyncRuns", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    @Transactional
    public void cleanupOldSyncRuns() {
        int deleted = syncRunRepository.deleteOlderThan(LocalDateTime.now().minusDays(90));
        if (deleted > 0) {
            log.info("오래된 작업 이력 정리 완료 - 건수={}", deleted);
        }
    }
}
