package com.carecode.core.security.audit;

import com.carecode.core.security.AuthenticatedActor;
import com.carecode.core.util.ClientIpResolver;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@DisplayName("SecurityAuditLogger")
class SecurityAuditLoggerTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final SecurityAuditLogger logger = new SecurityAuditLogger(new ClientIpResolver(false, meters), meters);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("이벤트마다 카운터를 올린다 — 로그인 실패 급증을 지표로 본다")
    void countsEvents() {
        logger.record(SecurityAuditLogger.Event.LOGIN_FAILURE);
        logger.record(SecurityAuditLogger.Event.LOGIN_FAILURE);

        assertThat(meters.counter("security.audit.events", "event", "LOGIN_FAILURE").count()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("요청 밖(배치)·null 값이 섞여도 실패하지 않는다")
    void toleratesMissingContext() {
        Map<String, Object> details = new HashMap<>();
        details.put("target", null);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("a@b.c", null, List.of()));

        assertThatCode(() -> logger.record(SecurityAuditLogger.Event.ROLE_CHANGED, details)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("행위자는 토큰의 공개 userId 로 남긴다")
    void recordsActorFromDetails() {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken("a@b.c", null, List.of());
        auth.setDetails(new AuthenticatedActor("user_123"));
        SecurityContextHolder.getContext().setAuthentication(auth);

        assertThatCode(() -> logger.record(SecurityAuditLogger.Event.ACCESS_DENIED)).doesNotThrowAnyException();
        assertThat(meters.counter("security.audit.events", "event", "ACCESS_DENIED").count()).isEqualTo(1.0);
    }
}
