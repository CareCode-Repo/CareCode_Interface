package com.carecode.core.exception;

/**
 * 동의가 없어 막혔음을 클라이언트가 구분할 수 있게 하는 예외. 전역 예외 핸들러가 필요한 동의 종류를 응답에 담는다.
 *
 * <p>동의 종류를 열거형이 아닌 <b>문자열로</b> 들고 있어, {@code core/exception} 과 핸들러가 사용자 도메인의
 * {@code ConsentType} 에 의존하지 않는다.
 *
 * @see com.carecode.domain.user.service.ConsentGuard
 */
public class ConsentRequiredException extends CareServiceException {

    private final String consentType;
    private final String displayName;
    private final boolean sensitive;

    public ConsentRequiredException(String consentType, String displayName, boolean sensitive) {
        super(displayName + " 동의가 필요합니다.");
        this.consentType = consentType;
        this.displayName = displayName;
        this.sensitive = sensitive;
    }

    /** 동의 종류 코드. 클라이언트가 어떤 동의 화면을 띄울지 고르는 값이다. */
    public String getConsentType() {
        return consentType;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** 민감정보 동의인지. 화면이 안내 문구를 다르게 띄운다. */
    public boolean isSensitive() {
        return sensitive;
    }
}
