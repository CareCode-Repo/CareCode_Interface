package com.carecode.core.handler;

import com.carecode.core.security.audit.SecurityAuditLogger;
import com.carecode.core.exception.*;
import com.carecode.core.ops.OperationalAlerter;
import com.carecode.core.exception.ConsentRequiredException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/** 전역 예외 핸들러 모든 예외를 일관된 형식으로 처리 */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class CustomizedResponseEntityExceptionHandler {

    private final OperationalAlerter alerter;
    private final SecurityAuditLogger auditLogger;

    // CareCodeException 계층의 예외 처리
    @ExceptionHandler(CareCodeException.class)
    public ResponseEntity<ErrorResponse> handleCareCodeException(CareCodeException ex, WebRequest request) {
        log.warn("CareCodeException 발생: {} - {}", ex.getErrorCode().getCode(), ex.getMessage());
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ex.getErrorCode(),
            ex.getMessage(),
            request.getDescription(false)
        );
        
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.getHttpStatus());
        if (ex instanceof RateLimitExceededException rateLimited && rateLimited.getRetryAfterSeconds() > 0) {
            builder.header(org.springframework.http.HttpHeaders.RETRY_AFTER, String.valueOf(rateLimited.getRetryAfterSeconds()));
        }
        return builder.body(errorResponse);
    }

    // UserNotFoundException 처리 (하위 호환성 유지)
    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleUserNotFoundException(UserNotFoundException ex, WebRequest request) {
        log.warn("UserNotFoundException 발생: {}", ex.getMessage());
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.USER_NOT_FOUND,
            ex.getMessage(),
            request.getDescription(false)
        );
        
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(errorResponse);
    }

    // ResourceNotFoundException 처리 (하위 호환성 유지)
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleResourceNotFoundException(ResourceNotFoundException ex, WebRequest request) {
        log.warn("ResourceNotFoundException 발생: {}", ex.getMessage());
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.RESOURCE_NOT_FOUND,
            ex.getMessage(),
            request.getDescription(false)
        );
        
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(errorResponse);
    }

    /**
     * BusinessException 처리 (하위 호환성 유지).
     *
     * <p>예전에는 여기서 ErrorCode 를 {@code INVALID_INPUT} 으로, 상태를 400 으로 고정했다.
     * {@code BusinessException} 은 {@code CareCodeException} 의 하위 타입이라 자기 ErrorCode 와
     * HttpStatus 를 이미 들고 있는데, 그 값을 통째로 버린 것이다.
     *
     * <p>그래서 세션 만료·권한 없음이 전부 400 으로 나갔다.
     * 프런트 인터셉터는 <b>401 에서만</b> 토큰을 갱신하고 로그인으로 보내므로,
     * 만료된 세션으로 건강기록이나 알림에 접근하면 갱신도 재로그인도 일어나지 않고
     * "입력값이 유효하지 않습니다" 만 보였다. (해당 경로 9곳: HealthService 6, NotificationService 2, JwtService 1)
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException ex, WebRequest request) {
        log.warn("BusinessException 발생: {} - {}", ex.getErrorCode().getCode(), ex.getMessage());

        ErrorResponse errorResponse = ErrorResponse.of(
            ex.getErrorCode(),
            ex.getMessage(),
            request.getDescription(false)
        );

        return ResponseEntity
                .status(ex.getHttpStatus())
                .body(errorResponse);
    }

    /** 동의가 없어 막힌 경우. 클라이언트가 어떤 동의를 받아야 하는지 알아야 화면을 띄울 수 있다. */
    @ExceptionHandler(ConsentRequiredException.class)
    public ResponseEntity<Map<String, Object>> handleConsentRequired(
            ConsentRequiredException ex, WebRequest request) {
        log.info("동의 미완료로 접근 차단: {}", ex.getConsentType());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "CONSENT_REQUIRED");
        body.put("consentType", ex.getConsentType());
        body.put("displayName", ex.getDisplayName());
        body.put("sensitive", ex.isSensitive());
        body.put("message", ex.getMessage());
        body.put("path", request.getDescription(false));

        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body);
    }

    // CareServiceException 처리 (하위 호환성 유지)
    @ExceptionHandler(CareServiceException.class)
    public ResponseEntity<ErrorResponse> handleCareServiceException(CareServiceException ex, WebRequest request) {
        log.error("CareServiceException 발생: {} - {}", ex.getErrorCode(), ex.getMessage(), ex);

        ErrorCode errorCode = resolveCareServiceErrorCode(ex.getErrorCode());
        
        ErrorResponse errorResponse = ErrorResponse.of(
            errorCode,
            ex.getMessage(),
            request.getDescription(false)
        );
        
        return ResponseEntity
                .status(errorCode.getHttpStatus())
                .body(errorResponse);
    }

    private ErrorCode resolveCareServiceErrorCode(String careServiceErrorCode) {
        if ("UNAUTHORIZED".equalsIgnoreCase(careServiceErrorCode)) {
            return ErrorCode.UNAUTHORIZED;
        }
        if ("FORBIDDEN".equalsIgnoreCase(careServiceErrorCode)) {
            return ErrorCode.FORBIDDEN;
        }
        if ("USER_NOT_FOUND".equalsIgnoreCase(careServiceErrorCode)) {
            return ErrorCode.USER_NOT_FOUND;
        }
        if (careServiceErrorCode != null && careServiceErrorCode.startsWith("KAKAO")) {
            return ErrorCode.INVALID_INPUT;
        }
        return ErrorCode.INTERNAL_SERVER_ERROR;
    }

    // PolicyNotFoundException 처리 (하위 호환성 유지)
    @ExceptionHandler(PolicyNotFoundException.class)
    public ResponseEntity<ErrorResponse> handlePolicyNotFoundException(PolicyNotFoundException ex, WebRequest request) {
        log.warn("PolicyNotFoundException 발생: {}", ex.getMessage());
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.POLICY_NOT_FOUND,
            ex.getMessage(),
            request.getDescription(false)
        );
        
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(errorResponse);
    }

    // CareFacilityNotFoundException 처리 (하위 호환성 유지)
    @ExceptionHandler(CareFacilityNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleCareFacilityNotFoundException(CareFacilityNotFoundException ex, WebRequest request) {
        log.warn("CareFacilityNotFoundException 발생: {}", ex.getMessage());
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.CARE_FACILITY_NOT_FOUND,
            ex.getMessage(),
            request.getDescription(false)
        );
        
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(errorResponse);
    }

    // Validation 예외 처리 (@Valid 실패)
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationException(MethodArgumentNotValidException ex, WebRequest request) {
        log.warn("Validation 실패: {}", ex.getMessage());
        
        Map<String, String> errors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .collect(Collectors.toMap(
                    FieldError::getField,
                    error -> error.getDefaultMessage() != null ? error.getDefaultMessage() : "유효하지 않은 값입니다",
                    (existing, replacement) -> existing
                ));
        
        String details = errors.entrySet().stream()
                .map(e -> e.getKey() + ": " + e.getValue())
                .collect(Collectors.joining(", "));
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.INVALID_INPUT,
            "입력값 검증에 실패했습니다",
            details
        );
        
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(errorResponse);
    }

    // IllegalArgumentException 처리
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgumentException(IllegalArgumentException ex, WebRequest request) {
        log.warn("IllegalArgumentException 발생: {}", ex.getMessage());
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.INVALID_INPUT,
            ex.getMessage(),
            request.getDescription(false)
        );
        
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(errorResponse);
    }

    // @PreAuthorize 거부는 권한 문제지 장애가 아니다.
    // 그냥 두면 최후 핸들러가 500 을 주고 운영 알림이 울린다.
    @ExceptionHandler(AuthorizationDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAuthorizationDenied(AuthorizationDeniedException ex, WebRequest request) {
        auditLogger.record(SecurityAuditLogger.Event.ACCESS_DENIED, java.util.Map.of("layer", "method"));

        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.FORBIDDEN,
            "접근 권한이 없습니다",
            request.getDescription(false)
        );

        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(errorResponse);
    }

    // 없는 URL 은 잘못된 요청이지 장애가 아니다.
    // 그냥 두면 아래 최후 핸들러가 500 으로 응답하고 운영 알림까지 울린다.
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResourceFound(NoResourceFoundException ex, WebRequest request) {
        log.warn("존재하지 않는 경로 요청: {}", ex.getResourcePath());

        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.RESOURCE_NOT_FOUND,
            "요청하신 경로를 찾을 수 없습니다",
            request.getDescription(false)
        );

        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(errorResponse);
    }

    /**
     * 클라이언트가 잘못 보낸 요청.
     *
     * <p>이 클래스는 ResponseEntityExceptionHandler 를 상속하지 않고 아래에 Exception 최후 핸들러를
     * 두고 있다. 그래서 스프링이 원래 4xx 로 바꿔주던 예외가 전부 최후 핸들러에 잡혀
     * <b>500 + Slack 운영 알림</b>이 됐다. 실측으로 확인했다(ClientErrorStatusTest, 수정 전 5건 전부 500).
     * 깨진 JSON 하나, 파라미터 하나 빠진 요청마다 알림이 울리면 진짜 장애가 그 소음에 묻힌다.
     * 없는 URL(404)·권한 거부(403)를 걸러낸 것과 같은 이유다.
     *
     * <p>메시지에 예외 원문을 넣지 않는다. 역직렬화 오류 메시지에는 내부 클래스명과
     * 필드 구조가 그대로 들어 있다.
     */
    @ExceptionHandler({
            org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.multipart.support.MissingServletRequestPartException.class,
            org.springframework.web.bind.MissingPathVariableException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception ex, WebRequest request) {
        log.warn("잘못된 요청: {} - {}", ex.getClass().getSimpleName(), request.getDescription(false));

        // Java 17 이라 타입 패턴 switch 대신 instanceof 로 가른다.
        String message = "잘못된 요청입니다";
        if (ex instanceof org.springframework.http.converter.HttpMessageNotReadableException) {
            message = "요청 본문을 읽을 수 없습니다";
        } else if (ex instanceof org.springframework.web.bind.MissingServletRequestParameterException e) {
            message = "필수 파라미터가 없습니다: " + e.getParameterName();
        } else if (ex instanceof org.springframework.web.method.annotation.MethodArgumentTypeMismatchException e) {
            message = "파라미터 형식이 올바르지 않습니다: " + e.getName();
        } else if (ex instanceof org.springframework.web.multipart.support.MissingServletRequestPartException e) {
            message = "필수 파일이 없습니다: " + e.getRequestPartName();
        }

        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(ErrorCode.INVALID_INPUT, message, request.getDescription(false)));
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(
            org.springframework.web.HttpRequestMethodNotSupportedException ex, WebRequest request) {
        log.warn("지원하지 않는 메서드: {} {}", ex.getMethod(), request.getDescription(false));
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ErrorResponse.of(ErrorCode.INVALID_INPUT,
                        "지원하지 않는 메서드입니다: " + ex.getMethod(), request.getDescription(false)));
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaTypeNotSupported(
            org.springframework.web.HttpMediaTypeNotSupportedException ex, WebRequest request) {
        log.warn("지원하지 않는 Content-Type: {} {}", ex.getContentType(), request.getDescription(false));
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ErrorResponse.of(ErrorCode.INVALID_INPUT,
                        "지원하지 않는 Content-Type 입니다", request.getDescription(false)));
    }

    /** 업로드 크기 초과. spring.servlet.multipart.max-file-size(10MB) 를 넘으면 여기로 온다. */
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleMaxUploadSize(
            org.springframework.web.multipart.MaxUploadSizeExceededException ex, WebRequest request) {
        log.warn("업로드 크기 초과: {}", request.getDescription(false));
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(ErrorResponse.of(ErrorCode.INVALID_INPUT,
                        "파일이 너무 큽니다", request.getDescription(false)));
    }

    // 모든 예외 처리 (최후의 수단)
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleAllExceptions(Exception ex, WebRequest request) {
        log.error("예상치 못한 예외 발생", ex);
        // 5xx 는 사용자가 이미 실패를 겪은 뒤다. 로그만 남기면 아무도 모른 채 지나간다.
        alerter.alert("unhandled-" + ex.getClass().getSimpleName(),
                "처리되지 않은 예외: " + ex.getClass().getSimpleName(),
                ex.getMessage() + System.lineSeparator() + request.getDescription(false));
        
        ErrorResponse errorResponse = ErrorResponse.of(
            ErrorCode.INTERNAL_SERVER_ERROR,
            "서버 내부 오류가 발생했습니다",
            request.getDescription(false)
        );
        
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(errorResponse);
    }
}