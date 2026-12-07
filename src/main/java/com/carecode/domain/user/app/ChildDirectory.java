package com.carecode.domain.user.app;

import java.util.List;

/**
 * 자녀 정보를 다른 도메인(health·policy·facility)에 내주는 읽기 전용 입구.
 *
 * <p>소유권 검증과 월령 계산({@link ChildView#ageMonths})이 복제돼 어긋나지 않도록 읽기는 이 입구로만 받는다.
 * 엔티티 대신 {@link ChildView} 를 돌려주므로 쓰는 쪽이 자녀·사용자 정보를 고칠 수 없다.
 * 자녀 등록·수정·삭제는 {@code user} 도메인 안에서만 한다.
 */
public interface ChildDirectory {

    /**
     * 한 사용자의 자녀 목록. 최근에 등록한 순이다.
     *
     * <p>등록된 자녀가 없으면 빈 목록이다. 호출하는 쪽은 그 경우를 "0개월 아이" 로 바꾸지
     * 말고 추천을 내지 않는 쪽으로 처리해야 한다.
     */
    List<ChildView> childrenOf(Long userId);

    /**
     * 그 사용자의 자녀인지 확인하고 돌려준다.
     *
     * <p>없는 자녀와 남의 자녀를 <b>구분하지 않고</b> 둘 다 "찾을 수 없다" 로 끝낸다.
     * 403 과 404 를 나눠 주면 ID 를 훑어 "이 번호는 누군가의 자녀" 라는 사실을 알아낼 수 있다.
     *
     * @throws com.carecode.domain.user.exception.ChildNotFoundException 없거나 다른 사용자의 자녀일 때
     */
    ChildView requireOwnedChild(Long childId, Long parentUserId);
}
