package com.carecode.core;

import com.carecode.core.ratelimit.RateLimitCounter;
import com.carecode.core.security.audit.SecurityAuditLogger;
import com.carecode.core.util.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 전 구간 기본 rate limit.
 *
 * <ul>
 *   <li>인증된 사용자: userId 기반 분당 300회 (NAT/공유 IP 환경 대응)</li>
 *   <li>미인증 요청: IP 기반 분당 120회</li>
 *   <li>민감 엔드포인트(로그인·가입·인증코드): IP 기반 분당 30회</li>
 * </ul>
 *
 * <p>여기는 어디까지나 하한선이다. 호출 한 건이 비용이 되는 API(챗봇의 LLM 호출)나
 * 무차별 대입 대상(로그인, 인증코드 검증)은 이 값으로 부족하므로
 * {@code @RateLimit} 으로 엔드포인트별 상한을 따로 건다.
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitCounter counter;
    private final ClientIpResolver clientIpResolver;
    private final SecurityAuditLogger auditLogger;

    private static final String RATE_LIMIT_KEY_PREFIX = "ratelimit:";
    private static final int AUTHENTICATED_LIMIT    = 300;  // 인증 사용자 (userId 기준)
    private static final int ANONYMOUS_LIMIT        = 120;  // 미인증 (IP 기준)
    private static final int PUBLIC_SENSITIVE_LIMIT = 30;   // 로그인·가입 등 민감 엔드포인트
    private static final Duration WINDOW_DURATION = Duration.ofMinutes(1);

    /**
     * 낮은 한도를 적용할 공개 엔드포인트.
     *
     * <p>예전에는 {@code /api/v1/contact}, {@code /api/v1/auth/signup} 을 보고 있었다.
     * 이 애플리케이션에는 {@code /api/v1} 로 매핑된 컨트롤러가 하나도 없어서
     * (BaseController 의 {@code @RequestMapping("/api/v1")} 은 하위 클래스가 전부 덮어쓴다)
     * 민감 엔드포인트 등급이 한 번도 적용된 적이 없었다.
     */
    private static final List<String> PUBLIC_SENSITIVE_PREFIXES = List.of(
            "/auth/login",
            "/auth/register",
            "/auth/refresh",
            "/auth/send-code",
            "/auth/verify-code",
            "/auth/kakao"
    );

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String path = request.getRequestURI();

        // 민감 공개 엔드포인트는 로그인 여부와 무관하게 IP 기준 낮은 한도
        if (isPublicSensitiveEndpoint(path)) {
            return checkLimit("ip:" + clientIpResolver.resolve(request), PUBLIC_SENSITIVE_LIMIT, response);
        }

        // 인증된 사용자 → 계정 기준 (NAT 뒤 사용자들이 한도를 나눠 쓰지 않는다)
        String principal = RateLimitCounter.currentPrincipal();
        if (principal != null) {
            return checkLimit("user:" + principal, AUTHENTICATED_LIMIT, response);
        }

        return checkLimit("ip:" + clientIpResolver.resolve(request), ANONYMOUS_LIMIT, response);
    }

    private boolean checkLimit(String keyBody, int limit, HttpServletResponse response) throws Exception {
        var usage = counter.hit(RATE_LIMIT_KEY_PREFIX + keyBody, WINDOW_DURATION).orElse(null);
        if (usage == null) {
            // 카운터를 못 읽었다. 제한을 걸 근거가 없으므로 통과시킨다(fail-open).
            return true;
        }

        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, limit - usage.count())));
        response.setHeader("X-RateLimit-Reset", String.valueOf(Instant.now().plus(usage.resetIn()).getEpochSecond()));

        if (usage.exceeds(limit)) {
            // 한도를 처음 넘는 순간만 남긴다. 넘은 뒤의 요청마다 쓰면 공격 트래픽이 그대로 로그 폭주가 된다.
            if (usage.count() == limit + 1L) {
                auditLogger.record(SecurityAuditLogger.Event.RATE_LIMITED,
                        Map.of("scope", "global", "limit", limit, "key_type", keyBody.substring(0, keyBody.indexOf(':'))));
            }
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(usage.retryAfterSeconds()));
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"success\":false,\"message\":\"요청이 너무 많습니다. 잠시 후 다시 시도해주세요.\",\"errorCode\":\"RATE_LIMIT_EXCEEDED\"}");
            return false;
        }
        return true;
    }

    /** 공개 API 중 민감한 엔드포인트 (낮은 rate limit 적용) */
    private boolean isPublicSensitiveEndpoint(String path) {
        return PUBLIC_SENSITIVE_PREFIXES.stream().anyMatch(path::startsWith);
    }
}
