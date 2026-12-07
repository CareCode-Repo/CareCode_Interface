package com.carecode.domain.user.app;

/**
 * 다른 도메인이 "이 사용자가 남긴 데이터가 몇 건인지" 를 user 도메인에 알려 주는 입구.
 *
 * <p>user 는 모든 도메인이 기대는 쪽이라 health·community 를 직접 알면 순환 의존이 된다.
 * 그래서 인터페이스는 user 가 갖고, 구현은 데이터를 가진 도메인이 {@code app} 패키지에 둔다.
 */
public interface UserContentCounter {

    UserContentKind kind();

    long countByUser(Long userId);
}
