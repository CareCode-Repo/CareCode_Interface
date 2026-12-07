package com.carecode.domain.health.growth;

/** WHO 아동 성장 표준의 LMS 파라미터. 연령(개월)·성별마다 L(왜도), M(중앙값), S(변동계수)로 z-score 를 계산한다. */
public record GrowthStandard(int ageMonths, double l, double m, double s) {
}
