package com.carecode.domain.health.dto.response;

import java.util.List;

/**
 * 아이 연령 기준 연계 추천.
 *
 * <p>추천 정책·시설은 <b>이름 문자열만</b> 담는다(id 가 필요하면 정책·시설 쪽 추천 API 를 쓴다).
 * {@code childAge} 는 <b>개월</b>이며, 자녀·생년월일이 없으면 {@code null} 이고 추천도 비어 있다 —
 * 모르는 나이를 0 으로 바꾸면 신생아 정책이 추천된다.
 * 시설의 {@code AGE_RANGE_MIN/MAX} 는 대부분 비어 있어 시설 추천은 사실상 연령 조건이 없다.
 */
public record HealthRecommendationResponse(
        String userId,
        Integer childAge,
        List<String> recommendedPolicies,
        List<String> recommendedFacilities,
        String nudgeMessage) {
}
