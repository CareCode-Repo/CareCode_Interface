package com.carecode.core.exception;

import lombok.Getter;

/** Rate limit 초과 시 발생하는 예외 (HTTP 429). 응답의 Retry-After 헤더가 retryAfterSeconds 를 쓴다. */
@Getter
public class RateLimitExceededException extends CareCodeException {

    /** 다시 시도할 수 있을 때까지의 초. 모르면 0 (헤더를 붙이지 않는다). */
    private final long retryAfterSeconds;

    public RateLimitExceededException() {
        super(ErrorCode.RATE_LIMIT_EXCEEDED);
        this.retryAfterSeconds = 0;
    }

    public RateLimitExceededException(String message) {
        this(message, 0);
    }

    public RateLimitExceededException(String message, long retryAfterSeconds) {
        super(ErrorCode.RATE_LIMIT_EXCEEDED, message);
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
