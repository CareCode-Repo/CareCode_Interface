package com.carecode.core.aspect;

import com.carecode.core.annotation.RateLimit;
import com.carecode.core.exception.RateLimitExceededException;
import com.carecode.core.ratelimit.RateLimitCounter;
import com.carecode.core.security.audit.SecurityAuditLogger;
import com.carecode.core.util.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.util.Map;

/**
 * {@code @RateLimit} 이 붙은 메서드의 엔드포인트별 요청 수 제한.
 *
 * <p>카운터는 Redis 에 둔다(다중 인스턴스에서도 한도가 공유된다). 증가·만료는 {@link RateLimitCounter}
 * 가 원자적으로 처리하고, Redis 장애 시에는 통과시킨다(fail-open).
 */
@Aspect
@Component
@RequiredArgsConstructor
public class RateLimitingAspect {

    private static final String KEY_PREFIX = "ratelimit:method:";

    private final RateLimitCounter counter;
    private final ClientIpResolver clientIpResolver;
    private final SecurityAuditLogger auditLogger;

    @Around("@annotation(rateLimit)")
    public Object rateLimit(ProceedingJoinPoint joinPoint, RateLimit rateLimit) throws Throwable {
        String key = KEY_PREFIX + generateKey(joinPoint, rateLimit);

        var usage = counter.hit(key, Duration.ofSeconds(rateLimit.windowSeconds())).orElse(null);
        if (usage != null && usage.exceeds(rateLimit.requests())) {
            if (usage.count() == rateLimit.requests() + 1L) {
                auditLogger.record(SecurityAuditLogger.Event.RATE_LIMITED, Map.of(
                        "scope", joinPoint.getSignature().toShortString(),
                        "limit", rateLimit.requests()));
            }
            throw new RateLimitExceededException(rateLimit.message(), usage.retryAfterSeconds());
        }

        return joinPoint.proceed();
    }

    /**
     * 호출자별 카운터 키를 만든다.
     *
     * <p>로그인한 요청은 IP 가 아니라 계정으로 센다. IP 로만 세면 (1) 같은 회사·학교·통신사 NAT
     * 뒤의 사용자들이 한도를 나눠 쓰게 되고, (2) 챗봇처럼 계정 단위로 비용이 나가는 API 에서
     * 한 사람이 IP 만 바꿔가며 한도를 초과할 수 있다.
     *
     * <p>비로그인 요청(로그인·회원가입·인증코드 발송)은 계정이 없으므로 IP 로 센다.
     */
    private String generateKey(ProceedingJoinPoint joinPoint, RateLimit rateLimit) {
        String methodName = joinPoint.getSignature().toShortString();

        if (!rateLimit.perUser()) {
            return methodName;
        }

        String principal = RateLimitCounter.currentPrincipal();
        if (principal != null) {
            return methodName + ":user:" + principal;
        }

        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return methodName;
        }

        HttpServletRequest request = attributes.getRequest();
        return methodName + ":ip:" + clientIpResolver.resolve(request);
    }
}
