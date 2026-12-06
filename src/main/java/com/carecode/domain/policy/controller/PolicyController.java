package com.carecode.domain.policy.controller;

import com.carecode.core.annotation.LogExecutionTime;
import com.carecode.core.annotation.ValidateLocation;
import com.carecode.core.web.BaseController;
import com.carecode.core.util.PageRequestUtil;
import com.carecode.domain.user.app.CurrentUserFacade;
import com.carecode.core.exception.CareServiceException;
import com.carecode.domain.policy.exception.PolicyNotFoundException;
import com.carecode.domain.policy.dto.request.BenefitAmountReportRequest;
import com.carecode.domain.policy.dto.response.BenefitAmountConsensusResponse;
import com.carecode.domain.policy.dto.response.MissedBenefitSummaryResponse;
import com.carecode.domain.policy.dto.response.PersonalizedPolicyResponse;
import com.carecode.domain.policy.dto.response.RegionalBenefitComparisonResponse;
import com.carecode.domain.policy.dto.response.PolicyDto;
import com.carecode.domain.policy.dto.request.PolicySearchRequest;
import com.carecode.domain.policy.dto.response.PolicyListResponse;
import com.carecode.domain.policy.dto.response.PolicyStatsSimpleResponse;
import com.carecode.domain.policy.dto.response.PolicyBookmarkResponse;
import com.carecode.domain.policy.app.PolicyFacade;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import com.carecode.core.handler.ApiSuccess;
import java.util.Date;

/** 육아 정책 API 컨트롤러 정부 육아 정책 정보 제공 및 검색 서비스 */
@RestController
@RequestMapping("/policies")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "육아 정책", description = "육아 정책 정보 및 검색 API")
public class PolicyController extends BaseController {

    private final PolicyFacade policyFacade;
    private final CurrentUserFacade currentUserFacade;

    // 전체 정책 목록 조회
    @GetMapping
    @LogExecutionTime
    @Operation(summary = "전체 정책 목록 조회", description = "등록된 모든 육아 정책 목록 조회")
    public ResponseEntity<List<PolicyDto>> getAllPolicies(
            @Parameter(description = "페이지 번호 (0부터)") @RequestParam(required = false) Integer page,
            @Parameter(description = "페이지 크기 (최대 200)") @RequestParam(required = false) Integer size) {
        log.info("전체 정책 목록 조회");
        List<PolicyDto> policies = policyFacade.getAllPolicies(
                PageRequestUtil.normalizePage(page), PageRequestUtil.normalizeSize(size));
        return ResponseEntity.ok(policies);
    }

    // 정책 상세 정보 조회
    @GetMapping("/{policyId}")
    @LogExecutionTime
    @Operation(summary = "정책 상세 조회", description = "정책 ID로 특정 육아 정책의 상세 정보 조회")
    public ResponseEntity<PolicyDto> getPolicy(
            @Parameter(description = "정책 ID", required = true) @PathVariable Long policyId) {
        log.info("정책 상세 조회: 정책ID={}", policyId);

        try {
            PolicyDto policy = policyFacade.getPolicyById(policyId);
            return ResponseEntity.ok(policy);
        } catch (PolicyNotFoundException e) {
            log.error("정책을 찾을 수 없음: {}", e.getMessage());
            throw e;
        }
    }

    // 정책 검색 (페이징)
    @PostMapping("/search")
    @LogExecutionTime
    @Operation(summary = "정책 검색", description = "다양한 조건으로 육아 정책 검색")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "검색 성공",
            content = @Content(schema = @Schema(implementation = PolicyListResponse.class))),
        @ApiResponse(responseCode = "400", description = "잘못된 요청"),
        @ApiResponse(responseCode = "500", description = "서버 오류")
    })
    public ResponseEntity<PolicyListResponse> searchPolicies(
            @Parameter(description = "검색 조건", required = true) @RequestBody PolicySearchRequest request) {
        log.info("정책 검색: 키워드={}, 카테고리={}, 지역={}",
                request.getKeyword(), request.getCategory(), request.getLocation());

        try {
            PolicyListResponse response = policyFacade.searchPolicies(request);
            return ResponseEntity.ok(response);
        } catch (CareServiceException e) {
            log.error("정책 검색 오류: {}", e.getMessage());
            throw e;
        }
    }

    // 카테고리별 정책 조회
    @GetMapping("/category/{category}")
    @LogExecutionTime
    @Operation(summary = "카테고리별 정책 조회", description = "특정 카테고리의 육아 정책 목록 조회")
    public ResponseEntity<List<PolicyDto>> getPoliciesByCategory(@Parameter(description = "정책 카테고리", required = true) @PathVariable String category) {
        log.info("카테고리별 정책 조회: 카테고리={}", category);

        try {
            List<PolicyDto> policies = policyFacade.getPoliciesByCategory(category);
            return ResponseEntity.ok(policies);
        } catch (CareServiceException e) {
            log.error("카테고리별 정책 조회 오류: {}", e.getMessage());
            throw e;
        }
    }

    // 지역별 정책 조회
    @GetMapping("/location/{location}")
    @LogExecutionTime
    @ValidateLocation
    @Operation(summary = "지역별 정책 조회", description = "특정 지역의 육아 정책 목록 조회")
    public ResponseEntity<List<PolicyDto>> getPoliciesByLocation(
            @Parameter(description = "지역명", required = true) @PathVariable String location) {
        log.info("지역별 정책 조회: 지역={}", location);

        try {
            List<PolicyDto> policies = policyFacade.getPoliciesByLocation(location);
            return ResponseEntity.ok(policies);
        } catch (CareServiceException e) {
            log.error("지역별 정책 조회 오류: {}", e.getMessage());
            throw e;
        }
    }

    // 연령대별 정책 조회
    @GetMapping("/age")
    @LogExecutionTime
    @Operation(summary = "연령대별 정책 조회", description = "월령 범위에 해당하는 정책 조회")
    public ResponseEntity<List<PolicyDto>> getPoliciesByAgeRange(
            @Parameter(description = "최소 월령", example = "0", required = true) @RequestParam Integer minAge,
            @Parameter(description = "최대 월령", example = "71", required = true) @RequestParam Integer maxAge) {
        log.info("연령대별 정책 조회: 최소연령={}, 최대연령={}", minAge, maxAge);

        try {
            List<PolicyDto> policies = policyFacade.getPoliciesByAgeRange(minAge, maxAge);
            return ResponseEntity.ok(policies);
        } catch (CareServiceException e) {
            log.error("연령대별 정책 조회 오류: {}", e.getMessage());
            throw e;
        }
    }

    // 인기 정책 조회
    @GetMapping("/popular")
    @LogExecutionTime
    @Operation(summary = "인기 정책 조회", description = "인기 있는 육아 정책 목록 조회")
    public ResponseEntity<List<PolicyDto>> getPopularPolicies(@Parameter(description = "조회할 정책 수", example = "10") @RequestParam(defaultValue = "10") Integer limit) {
        log.info("인기 정책 조회: 제한={}", limit);

        try {
            List<PolicyDto> policies = policyFacade.getPopularPolicies(limit);
            return ResponseEntity.ok(policies);
        } catch (CareServiceException e) {
            log.error("인기 정책 조회 오류: {}", e.getMessage());
            throw e;
        }
    }

    // 최신 정책 조회
    @GetMapping("/latest")
    @LogExecutionTime
    @Operation(summary = "최신 정책 조회", description = "최근 등록된 육아 정책 목록 조회")
    public ResponseEntity<List<PolicyDto>> getLatestPolicies(@Parameter(description = "조회할 정책 수", example = "10") @RequestParam(defaultValue = "10") Integer limit) {
        log.info("최신 정책 조회: 제한={}", limit);

        try {
            List<PolicyDto> policies = policyFacade.getLatestPolicies(limit);
            return ResponseEntity.ok(policies);
        } catch (CareServiceException e) {
            log.error("최신 정책 조회 오류: {}", e.getMessage());
            throw e;
        }
    }

    // 정책 조회수 증가
    @PostMapping("/{policyId}/view")
    @LogExecutionTime
    @Operation(summary = "정책 조회수 증가", description = "특정 정책의 조회수를 증가시킵니다")
    public ResponseEntity<ApiSuccess> incrementViewCount(@Parameter(description = "정책 ID", required = true) @PathVariable Long policyId) {
        log.info("정책 조회수 증가: 정책ID={}", policyId);
        
        try {
            policyFacade.incrementViewCount(policyId);
            return ResponseEntity.ok(ApiSuccess.builder().timestamp(new Date()).message("조회수가 증가되었습니다.").build());
        } catch (PolicyNotFoundException e) {
            log.error("정책을 찾을 수 없음: {}", e.getMessage());
            throw e;
        }
    }

    // 정책 카테고리 목록 조회
    @GetMapping("/categories")
    @LogExecutionTime
    @Operation(summary = "정책 카테고리 목록 조회")
    public ResponseEntity<List<String>> getPolicyCategories() {
        List<String> categories = policyFacade.getPolicyCategories();

        return ResponseEntity.ok(categories);
    }

    // 정책 통계 조회
    @GetMapping("/statistics")
    @LogExecutionTime
    @Operation(summary = "정책 통계 조회", description = "육아 정책 관련 통계 정보 조회")
    public ResponseEntity<PolicyStatsSimpleResponse> getPolicyStatistics() {
        PolicyStatsSimpleResponse stats = policyFacade.getPolicyStats();

        return ResponseEntity.ok(stats);
    }

    // 아이 연령별 정책 조회
    @GetMapping("/child-age")
    @LogExecutionTime
    @Operation(summary = "아이 연령별 정책 조회", description = "해당 월령의 아이가 받을 수 있는 정책 조회")
    public ResponseEntity<List<PolicyDto>> getPoliciesByChildAge(
            @Parameter(description = "아이 월령", example = "24", required = true) @RequestParam Integer childAge) {
        List<PolicyDto> policies = policyFacade.getPoliciesByChildAge(childAge);

        return ResponseEntity.ok(policies);
    }

    // 신청 기간이 유효한 정책 조회
    @GetMapping("/active")
    @LogExecutionTime
    @Operation(summary = "신청 기간이 유효한 정책 조회", description = "현재 신청 기간 내에 있는 정책 조회")
    public ResponseEntity<List<PolicyDto>> getActivePoliciesByDate() {
        List<PolicyDto> policies = policyFacade.getActivePoliciesByDate();

        return ResponseEntity.ok(policies);
    }

    @PostMapping("/{policyId}/bookmarks")
    @LogExecutionTime
    @Operation(summary = "정책 북마크 추가", description = "현재 로그인한 사용자의 정책 북마크 추가")
    public ResponseEntity<PolicyBookmarkResponse> addBookmark(
            @Parameter(description = "정책 ID", required = true) @PathVariable Long policyId) {
        PolicyBookmarkResponse response = policyFacade.addBookmark(getAuthenticatedUserCode(), policyId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/bookmarks")
    @LogExecutionTime
    @Operation(summary = "정책 북마크 목록", description = "현재 로그인한 사용자의 정책 북마크 목록 조회")
    public ResponseEntity<List<PolicyBookmarkResponse>> getBookmarks() {
        return ResponseEntity.ok(policyFacade.getBookmarks(getAuthenticatedUserCode()));
    }

    @DeleteMapping("/{policyId}/bookmarks")
    @LogExecutionTime
    @Operation(summary = "정책 북마크 삭제", description = "현재 로그인한 사용자의 정책 북마크 삭제")
    public ResponseEntity<ApiSuccess> removeBookmark(
            @Parameter(description = "정책 ID", required = true) @PathVariable Long policyId) {
        policyFacade.removeBookmark(getAuthenticatedUserCode(), policyId);
        return ResponseEntity.ok(ApiSuccess.builder().timestamp(new Date()).message("북마크가 삭제되었습니다.").build());
    }

    // 개인화 정책 추천
    @GetMapping("/recommendations")
    @LogExecutionTime
    @Operation(summary = "맞춤 정책 추천", description = "자녀 월령과 거주지에 맞는 정책을 추천")
    public ResponseEntity<List<PersonalizedPolicyResponse>> getRecommendations(
            @Parameter(description = "추천 개수", example = "10") @RequestParam(defaultValue = "10") Integer limit) {
        return ResponseEntity.ok(policyFacade.recommendPolicies(PageRequestUtil.normalizeSize(limit)));
    }

    // 놓친 지원금 발굴
    @GetMapping("/missed-benefits")
    @LogExecutionTime
    @Operation(summary = "놓친 지원금 조회", description = "자녀가 대상이었으나 지나간 지원금과 소급 가능 여부 조회")
    public ResponseEntity<MissedBenefitSummaryResponse> getMissedBenefits() {
        return ResponseEntity.ok(policyFacade.findMissedBenefits());
    }

    // 거주지별 지원금 비교
    @GetMapping("/regional-comparison")
    @LogExecutionTime
    @Operation(summary = "거주지별 지원금 비교", description = "지역별 예상 수령액을 계산해 현재 거주지와 비교")
    public ResponseEntity<RegionalBenefitComparisonResponse> compareRegionalBenefits(
            @Parameter(description = "자녀 ID (미지정 시 최근 등록 자녀)") @RequestParam(required = false) Long childId,
            @Parameter(description = "전망 기간(년)", example = "5") @RequestParam(required = false) Integer years,
            @Parameter(description = "상위 노출 지역 수", example = "10") @RequestParam(required = false) Integer limit) {
        return ResponseEntity.ok(policyFacade.compareRegionalBenefits(childId, years, limit));
    }

    // 실수령액 제보
    @PostMapping("/{policyId}/amount-reports")
    @LogExecutionTime
    @Operation(summary = "지원금 실수령액 제보", description = "받은 금액을 알려 정보를 함께 채웁니다")
    public ResponseEntity<BenefitAmountConsensusResponse> reportAmount(
            @Parameter(description = "정책 ID", required = true) @PathVariable Long policyId,
            @jakarta.validation.Valid @RequestBody BenefitAmountReportRequest request) {
        return ResponseEntity.ok(policyFacade.reportBenefitAmount(policyId, request));
    }

    @GetMapping("/{policyId}/amount-reports")
    @LogExecutionTime
    @Operation(summary = "제보 합의 현황", description = "확정까지 몇 명이 더 필요한지 조회")
    public ResponseEntity<BenefitAmountConsensusResponse> getAmountConsensus(
            @Parameter(description = "정책 ID", required = true) @PathVariable Long policyId) {
        return ResponseEntity.ok(policyFacade.getBenefitAmountConsensus(policyId));
    }

    private String getAuthenticatedUserCode() {
        return currentUserFacade.requireCurrentUserId();
    }
} 