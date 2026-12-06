package com.carecode.domain.health.controller;

import com.carecode.core.annotation.LogExecutionTime;
import com.carecode.domain.health.dto.response.SiblingOverviewResponse;
import com.carecode.domain.health.service.SiblingOverviewService;
import com.carecode.domain.health.dto.response.GrowthPointResponse;
import com.carecode.domain.health.dto.response.VaccinationScheduleResponse;
import com.carecode.domain.health.growth.GrowthMetric;
import com.carecode.domain.user.app.ChildDirectory;
import com.carecode.domain.user.app.CurrentUserFacade;
import com.carecode.domain.health.service.GrowthChartService;
import com.carecode.domain.health.service.VaccinationScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** 아이별 건강 정보 API: 예방접종·성장·타임라인·형제 통합 현황. 아이 등록·수정은 user 도메인의 ChildController 가 맡는다. */
@Slf4j
@RestController
@RequestMapping("/children")
@RequiredArgsConstructor
@Tag(name = "아이 건강", description = "예방접종 일정·성장 곡선·타임라인 API")
public class ChildHealthController {

    private final CurrentUserFacade currentUserFacade;
    private final ChildDirectory childDirectory;
    private final SiblingOverviewService siblingOverviewService;
    private final VaccinationScheduleService vaccinationScheduleService;
    private final GrowthChartService growthChartService;
    private final com.carecode.domain.health.timeline.ChildTimelineService timelineService;

    @GetMapping("/{childId}/timeline")
    @LogExecutionTime
    @Operation(summary = "아이 할 일 타임라인",
            description = "접종·검진 권장 시기·지원금 신청 마감·신학기를 한 축에 모아 날짜순으로 준다. "
                    + "놓친 항목(OVERDUE)은 구간 앞이라도 포함한다. 기본 12개월, 최대 36개월.")
    public ResponseEntity<com.carecode.domain.health.dto.response.ChildTimelineResponse> getTimeline(
            @PathVariable Long childId,
            @Parameter(description = "조회 기간(개월). 기본 12, 최대 36") @RequestParam(required = false) Integer months) {
        return ResponseEntity.ok(timelineService.timeline(childId, months));
    }

    @GetMapping("/{childId}/vaccinations")
    @LogExecutionTime
    @Operation(summary = "예방접종 일정 조회", description = "표준 일정에 따른 접종 예정일과 완료 여부 반환")
    public ResponseEntity<List<VaccinationScheduleResponse>> getVaccinationSchedule(@PathVariable Long childId) {
        requireOwnedChild(childId);
        return ResponseEntity.ok(vaccinationScheduleService.getSchedule(childId));
    }

    @GetMapping("/{childId}/vaccinations/overdue")
    @LogExecutionTime
    @Operation(summary = "미접종(기한 경과) 목록 조회")
    public ResponseEntity<List<VaccinationScheduleResponse>> getOverdueVaccinations(@PathVariable Long childId) {
        requireOwnedChild(childId);
        return ResponseEntity.ok(vaccinationScheduleService.getOverdue(childId));
    }

    @PatchMapping("/{childId}/vaccinations/{scheduleId}/complete")
    @LogExecutionTime
    @Operation(summary = "접종 완료 처리")
    public ResponseEntity<VaccinationScheduleResponse> completeVaccination(
            @PathVariable Long childId,
            @PathVariable Long scheduleId,
            @Parameter(description = "실제 접종일 (미지정 시 오늘)")
            @RequestParam(required = false) LocalDate completedDate) {
        requireOwnedChild(childId);
        return ResponseEntity.ok(vaccinationScheduleService.markCompleted(childId, scheduleId, completedDate));
    }

    @GetMapping("/{childId}/growth")
    @LogExecutionTime
    @Operation(summary = "성장 곡선 조회",
            description = "기록된 키/몸무게를 WHO 성장 표준과 비교한 백분위와 함께 반환"
                    + "백분위는 참고 지표이며 진단은 의료진 판단을 따릅니다.")
    public ResponseEntity<List<GrowthPointResponse>> getGrowthChart(
            @PathVariable Long childId,
            @Parameter(description = "지표 (WEIGHT 또는 HEIGHT)")
            @RequestParam(defaultValue = "WEIGHT") GrowthMetric metric) {
        return ResponseEntity.ok(growthChartService.getGrowthChart(childId, metric));
    }

    @GetMapping("/{childId}/growth/latest")
    @LogExecutionTime
    @Operation(summary = "최근 측정 백분위 조회")
    public ResponseEntity<GrowthPointResponse> getLatestGrowth(
            @PathVariable Long childId,
            @RequestParam(defaultValue = "WEIGHT") GrowthMetric metric) {
        return growthChartService.getLatestPercentile(childId, metric)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    // 형제자매 통합 조회
    @GetMapping("/overview")
    @Operation(summary = "자녀 통합 현황", description = "모든 자녀의 접종·대기·다자녀 혜택을 한 번에 조회")
    public ResponseEntity<SiblingOverviewResponse> overview() {
        return ResponseEntity.ok(siblingOverviewService.getOverview());
    }

    /** 남의 아이 ID 로 접종 기록을 열람·수정하지 못하게 소유권을 먼저 확인한다. */
    private void requireOwnedChild(Long childId) {
        childDirectory.requireOwnedChild(childId, currentUserFacade.requireCurrentUser().getId());
    }
}
