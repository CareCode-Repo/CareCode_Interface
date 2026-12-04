package com.carecode.core.config;

/**
 * 캐시 이름. 공공데이터(시설·정책)는 하루~일주일에 한 번 동기화로만 바뀌므로 읽기 대부분을 캐시로 받는다.
 * 동기화가 끝나면 {@code PublicDataCacheEvictor} 가 해당 캐시를 비운다. TTL 은 동기화 밖의 변경
 * (관리자 수정, 리뷰 평점, 조회수 순위)이 늦게 반영되는 최대 시간이다.
 */
public final class CacheNames {

    /** 시설 상세. 키: 시설 id. */
    public static final String CARE_FACILITY = "careFacility";
    /** 시설 목록(인기·신규). 키: 종류와 개수. */
    public static final String FACILITY_LISTS = "facilityLists";
    /** 정책 상세. 키: 정책 id. */
    public static final String POLICY = "policy";
    /** 정책 목록(인기·최신·카테고리). 키: 종류와 개수. */
    public static final String POLICY_LISTS = "policyLists";
    /** 집계 화면. 예약 수처럼 자주 바뀌는 값이 섞여 TTL 이 짧다. */
    public static final String STATISTICS = "statistics";

    /** 목록 캐시에 담는 최대 개수. 이보다 큰 요청은 캐시하지 않는다(키가 개수마다 늘지 않게). */
    public static final int MAX_CACHED_LIST_SIZE = 50;

    private CacheNames() {
    }
}
