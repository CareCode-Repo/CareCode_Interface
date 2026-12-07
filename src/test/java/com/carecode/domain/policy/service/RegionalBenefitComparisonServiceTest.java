package com.carecode.domain.policy.service;

import com.carecode.domain.policy.benefit.BenefitProjectionCalculator;
import com.carecode.core.exception.BusinessException;
import com.carecode.domain.user.app.CurrentUserFacade;
import com.carecode.domain.policy.dto.response.RegionalBenefitComparisonResponse;
import com.carecode.domain.policy.dto.response.RegionalBenefitResponse;
import com.carecode.domain.policy.entity.Policy;
import com.carecode.domain.policy.repository.PolicyRepository;
import com.carecode.domain.user.entity.Child;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.app.ChildDirectory;
import com.carecode.domain.user.app.ChildView;
import com.carecode.domain.analytics.service.EventLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("거주지별 지원금 비교")
class RegionalBenefitComparisonServiceTest {

    private PolicyRepository policyRepository;
    private ChildDirectory childDirectory;
    private RegionalBenefitComparisonService service;
    private User user;

    @BeforeEach
    void setUp() {
        policyRepository = mock(PolicyRepository.class);
        childDirectory = mock(ChildDirectory.class);
        CurrentUserFacade currentUserFacade = mock(CurrentUserFacade.class);

        user = User.builder().id(1L).name("부모").address("경기도 성남시 분당구").build();
        when(currentUserFacade.requireCurrentUser()).thenReturn(user);

        service = new RegionalBenefitComparisonService(
                policyRepository, childDirectory, currentUserFacade, mock(EventLogger.class),
                new BenefitProjectionCalculator());
    }

    @Test
    @DisplayName("전국 정책은 모든 지역에 공통으로 더한다")
    void addsNationwidePolicyToEveryRegion() {
        givenChildAgedMonths(0);
        givenPolicies(
                policy("부모급여", "전국", 0, 11, 1000000, "월지급"),
                policy("성남시 출산장려금", "성남시", 0, 11, 500000, "일시지급"),
                policy("OO군 출산장려금", "OO군", 0, 11, 3000000, "일시지급"));
        givenRegions("성남시", "OO군");

        RegionalBenefitComparisonResponse result = service.compare(null, 1, 10);

        // 전국 1,000,000 × 12개월 = 12,000,000 이 두 지역 모두에 포함된다
        assertThat(byRegion(result, "성남시").getTotalAmount()).isEqualTo(12_000_000 + 500_000);
        assertThat(byRegion(result, "OO군").getTotalAmount()).isEqualTo(12_000_000 + 3_000_000);
    }

    @Test
    @DisplayName("현재 거주지 대비 차액을 계산한다")
    void calculatesDifferenceFromCurrentRegion() {
        givenChildAgedMonths(0);
        givenPolicies(
                policy("성남시 지원", "성남시", 0, 11, 500000, "일시지급"),
                policy("OO군 지원", "OO군", 0, 11, 3000000, "일시지급"));
        givenRegions("성남시", "OO군");

        RegionalBenefitComparisonResponse result = service.compare(null, 1, 10);

        assertThat(result.getBaseRegion()).isEqualTo("성남시");
        assertThat(result.getBaseAmount()).isEqualTo(500_000);
        assertThat(byRegion(result, "OO군").getDifferenceFromBase()).isEqualTo(2_500_000);
        assertThat(byRegion(result, "성남시").getDifferenceFromBase()).isZero();
    }

    @Test
    @DisplayName("총액 내림차순으로 정렬한다")
    void sortsByTotalDescending() {
        givenChildAgedMonths(0);
        givenPolicies(
                policy("소액", "A시", 0, 11, 100000, "일시지급"),
                policy("고액", "B군", 0, 11, 5000000, "일시지급"));
        givenRegions("A시", "B군");

        RegionalBenefitComparisonResponse result = service.compare(null, 1, 10);

        assertThat(result.getRankings().get(0).getRegion()).isEqualTo("B군");
    }

    @Test
    @DisplayName("주소가 없으면 전국 정책만을 기준으로 삼는다")
    void fallsBackToNationwideWhenAddressMissing() {
        user.setAddress(null);
        givenChildAgedMonths(0);
        givenPolicies(
                policy("전국지원", "전국", 0, 11, 100000, "월지급"),
                policy("OO군 지원", "OO군", 0, 11, 3000000, "일시지급"));
        givenRegions("OO군");

        RegionalBenefitComparisonResponse result = service.compare(null, 1, 10);

        assertThat(result.getBaseRegion()).isNull();
        assertThat(result.getBaseAmount()).isEqualTo(1_200_000); // 전국 정책만
        assertThat(result.getDisclaimers()).anyMatch(d -> d.contains("주소가 등록되지 않아"));
    }

    @Test
    @DisplayName("현금이 아닌 혜택은 금액이 아니라 건수로 센다")
    void countsNonCashSeparately() {
        givenChildAgedMonths(0);
        givenPolicies(
                policy("무료검진", "A시", 0, 11, 300000, "무료검진"),
                policy("현금지원", "A시", 0, 11, 200000, "일시지급"));
        givenRegions("A시");

        RegionalBenefitResponse a = byRegion(service.compare(null, 1, 10), "A시");

        assertThat(a.getTotalAmount()).isEqualTo(200_000);
        assertThat(a.getCashPolicyCount()).isEqualTo(1);
        assertThat(a.getNonCashPolicyCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("금액이 없는 정책도 사라지지 않고 건수로 남는다")
    void countsPoliciesWithUnknownAmount() {
        givenChildAgedMonths(0);
        givenPolicies(
                policy("금액확인됨", "A시", 0, 11, 200000, "일시지급"),
                // 공공데이터는 금액을 숫자로 주지 않아 대부분 여기 해당한다
                policy("금액미상", "A시", 0, 11, null, "현금"));
        givenRegions("A시");

        RegionalBenefitResponse a = byRegion(service.compare(null, 1, 10), "A시");

        assertThat(a.getTotalAmount()).isEqualTo(200_000);
        assertThat(a.getCashPolicyCount()).isEqualTo(1);
        // 이게 없으면 "이 지역에 혜택이 하나뿐" 으로 오해하게 된다
        assertThat(a.getUnknownAmountCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("금액 미상이 있으면 과소 집계임을 알린다")
    void warnsWhenAmountsAreIncomplete() {
        givenChildAgedMonths(0);
        givenPolicies(policy("금액미상", "A시", 0, 11, null, "현금"));
        givenRegions("A시");

        assertThat(service.compare(null, 1, 10).getDisclaimers())
                .anyMatch(d -> d.contains("금액이 확인된 정책만 합산"));
    }

    @Test
    @DisplayName("중복 수급 불가 정책은 가장 큰 것 하나만 합산한다")
    void keepsOnlyBestInExclusionGroup() {
        givenChildAgedMonths(0);
        Policy parentAllowance = policy("부모급여", "A시", 0, 11, 1000000, "월지급");
        parentAllowance.setExclusionGroup("INFANT_CARE_0");
        Policy childcareFee = policy("보육료지원", "A시", 0, 11, 500000, "월지급");
        childcareFee.setExclusionGroup("INFANT_CARE_0");
        givenPolicies(parentAllowance, childcareFee);
        givenRegions("A시");

        RegionalBenefitResponse a = byRegion(service.compare(null, 1, 10), "A시");

        // 둘 다 더하면 1,800만원이 되지만 실제로는 하나만 받는다
        assertThat(a.getTotalAmount()).isEqualTo(12_000_000);
        assertThat(a.getCashPolicyCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("배타 그룹이 다르면 각각 합산한다")
    void addsAcrossDifferentGroups() {
        givenChildAgedMonths(0);
        Policy a1 = policy("부모급여", "A시", 0, 11, 1000000, "월지급");
        a1.setExclusionGroup("INFANT_CARE_0");
        Policy a2 = policy("누리과정", "A시", 0, 11, 300000, "월지급");
        a2.setExclusionGroup("PRESCHOOL_EDU");
        givenPolicies(a1, a2);
        givenRegions("A시");

        RegionalBenefitResponse a = byRegion(service.compare(null, 1, 10), "A시");

        assertThat(a.getTotalAmount()).isEqualTo(12_000_000 + 3_600_000);
        assertThat(a.getCashPolicyCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("금액 기여가 큰 정책을 근거로 노출한다")
    void exposesTopContributors() {
        givenChildAgedMonths(0);
        givenPolicies(
                policy("소액", "A시", 0, 11, 100000, "일시지급"),
                policy("고액", "A시", 0, 11, 900000, "일시지급"));
        givenRegions("A시");

        RegionalBenefitResponse a = byRegion(service.compare(null, 1, 10), "A시");

        assertThat(a.getTopContributors().get(0).getTitle()).isEqualTo("고액");
    }

    @Test
    @DisplayName("상위 노출 개수를 제한한다")
    void limitsRankingSize() {
        givenChildAgedMonths(0);
        givenPolicies(
                policy("a", "A시", 0, 11, 100000, "일시지급"),
                policy("b", "B시", 0, 11, 200000, "일시지급"),
                policy("c", "C시", 0, 11, 300000, "일시지급"));
        givenRegions("A시", "B시", "C시");

        assertThat(service.compare(null, 1, 2).getRankings()).hasSize(2);
    }

    @Test
    @DisplayName("추정치임을 항상 알린다")
    void alwaysMarksAsEstimate() {
        givenChildAgedMonths(0);
        givenPolicies(policy("지원", "A시", 0, 11, 100000, "일시지급"));
        givenRegions("A시");

        RegionalBenefitComparisonResponse result = service.compare(null, 1, 10);

        assertThat(result.getDataQuality()).isEqualTo("ESTIMATED");
        assertThat(result.getDisclaimers()).anyMatch(d -> d.contains("추정치"));
    }

    /**
     * 사용자가 고칠 수 있는 상태이므로 400 이어야 한다({@link BusinessException} =
     * {@code ErrorCode.INVALID_INPUT}). 전에는 {@code CareServiceException} 이라 500 이 나갔다.
     */
    @Test
    @DisplayName("자녀가 없으면 400 으로 알린다")
    void failsWithoutChild() {
        when(childDirectory.childrenOf(anyLong())).thenReturn(List.of());

        assertThatThrownBy(() -> service.compare(null, 5, 10))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("등록된 자녀가 없습니다");
    }

    @Test
    @DisplayName("생년월일이 없으면 400 으로 알린다")
    void failsWithoutBirthDate() {
        ChildView child = new ChildView(1L, "아이", null, "FEMALE", null);
        when(childDirectory.childrenOf(anyLong())).thenReturn(List.of(child));

        assertThatThrownBy(() -> service.compare(null, 5, 10))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("생년월일");
    }

    private void givenChildAgedMonths(int months) {
        ChildView child = new ChildView(1L, "아이", LocalDate.now().minusMonths(months), "FEMALE", null);
        when(childDirectory.childrenOf(anyLong())).thenReturn(List.of(child));
    }

    private void givenPolicies(Policy... policies) {
        when(policyRepository.findByIsActiveTrue()).thenReturn(List.of(policies));
    }

    private void givenRegions(String... regions) {
        when(policyRepository.findDistinctTargetRegions()).thenReturn(List.of(regions));
    }

    private RegionalBenefitResponse byRegion(RegionalBenefitComparisonResponse response, String region) {
        return response.getRankings().stream()
                .filter(r -> r.getRegion().equals(region))
                .findFirst()
                .orElseThrow(() -> new AssertionError(region + " 결과가 없습니다"));
    }

    private Policy policy(String title, String region, Integer ageMin, Integer ageMax,
                          Integer amount, String benefitType) {
        Policy p = new Policy();
        p.setTitle(title);
        p.setTargetRegion(region);
        p.setTargetAgeMin(ageMin);
        p.setTargetAgeMax(ageMax);
        p.setBenefitAmount(amount);
        p.setBenefitType(benefitType);
        p.setIsActive(true);
        return p;
    }
}
