package com.carecode.domain.user.app;

/**
 * 자녀가 새로 등록됐다. 등록과 같은 트랜잭션에서 동기로 전달된다.
 *
 * <p>health 가 이 이벤트를 받아 표준 예방접종 일정을 만든다. user 가 health 를 직접 부르면
 * 순환 의존이 되므로, 등록 이후에 할 일은 이벤트를 받는 쪽이 정한다.
 */
public record ChildRegisteredEvent(Long childId, Long parentUserId) {
}
