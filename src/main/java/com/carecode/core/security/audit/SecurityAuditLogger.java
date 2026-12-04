package com.carecode.core.security.audit;

import com.carecode.core.security.AuthenticatedActor;
import com.carecode.core.util.ClientIpResolver;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static net.logstash.logback.argument.StructuredArguments.entries;

/**
 * 보안 감사 이벤트.
 *
 * <p>일반 로그와 로거 이름({@value #LOGGER_NAME})을 나눠, 수집기에서 이 이름만 골라 장기 보관하거나
 * 경보를 걸 수 있게 한다. 운영(JSON) 로그에는 이벤트·대상·IP 가 필드로 들어가고, 요청 ID 는 MDC 로 함께 남는다.
 *
 * <p>개인정보는 남기지 않는다. 사람은 DB 의 사용자 PK(또는 공개 userId)로만 가리킨다 — 이메일·이름을 넣으면
 * 감사 로그가 그대로 개인정보 저장소가 되어 보관 기간·파기 의무가 따라붙는다.
 *
 * <p>이벤트마다 {@code security.audit.events{event=...}} 카운터를 올린다. 로그인 실패나 권한 거부가
 * 갑자기 늘어나는 것을 지표로 볼 수 있다.
 */
@Component
public class SecurityAuditLogger {

    public static final String LOGGER_NAME = "SECURITY_AUDIT";
    private static final Logger AUDIT = LoggerFactory.getLogger(LOGGER_NAME);

    public enum Event {
        LOGIN_SUCCESS,
        LOGIN_FAILURE,
        TOKEN_REJECTED,
        REFRESH_REJECTED,
        ACCESS_DENIED,
        RATE_LIMITED,
        SOCIAL_LINK_REFUSED,
        ROLE_CHANGED,
        ACCOUNT_DEACTIVATED,
        ACCOUNT_REACTIVATED,
        ACCOUNT_WITHDRAWN,
        ACCOUNT_DELETED_BY_USER
    }

    private final ClientIpResolver clientIpResolver;
    private final MeterRegistry meterRegistry;

    public SecurityAuditLogger(ClientIpResolver clientIpResolver, MeterRegistry meterRegistry) {
        this.clientIpResolver = clientIpResolver;
        this.meterRegistry = meterRegistry;
    }

    /** @param details 이벤트별 부가 정보. 개인정보를 넣지 않는다. null 값은 빠진다(Map.of 는 null 을 받지 않으니 호출부에서 String.valueOf 등으로 감싼다). */
    public void record(Event event, Map<String, ?> details) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("audit_event", event.name());
        if (details != null) {
            details.forEach((key, value) -> {
                if (value != null) {
                    fields.put(key, value);
                }
            });
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getDetails() instanceof AuthenticatedActor actor) {
            fields.putIfAbsent("actor", actor.userId());
        }
        currentRequest().ifPresent(request -> {
            fields.put("ip", clientIpResolver.resolve(request));
            fields.put("method", request.getMethod());
            fields.put("path", request.getRequestURI());
        });

        AUDIT.info("security audit {}", entries(fields));
        meterRegistry.counter("security.audit.events", "event", event.name()).increment();
    }

    public void record(Event event) {
        record(event, Map.of());
    }

    private static Optional<HttpServletRequest> currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return Optional.of(servletAttributes.getRequest());
        }
        return Optional.empty();
    }
}
