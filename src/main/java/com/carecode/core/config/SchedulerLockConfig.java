package com.carecode.core.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * 배치 작업 중복 실행 방지. 서버를 두 대 띄우면 같은 cron 이 두 번 돌아 공공데이터 동기화가 겹치고,
 * 알림 작업은 사용자에게 같은 알림을 두 번 보낸다. {@code @SchedulerLock} 이 붙은 작업은 DB 잠금을
 * 먼저 잡은 한 대에서만 돈다.
 *
 * <p>잠금 저장소로 Redis 가 아니라 DB 를 쓴다. 배치 작업은 어차피 DB 가 있어야 돌고, Redis 장애 때
 * 잠금을 못 잡아 작업이 통째로 건너뛰어지는 일을 피한다. 시각은 DB 기준이라 서버 간 시계 차이에 영향받지 않는다.
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT30M")
public class SchedulerLockConfig {

    @Bean
    public LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .withTableName("TBL_SHEDLOCK")
                .usingDbTime()
                .build());
    }
}
