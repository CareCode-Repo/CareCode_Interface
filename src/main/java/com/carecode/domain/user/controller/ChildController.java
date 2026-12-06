package com.carecode.domain.user.controller;

import com.carecode.core.annotation.LogExecutionTime;
import com.carecode.domain.user.dto.request.ChildCreateRequest;
import com.carecode.domain.user.dto.response.ChildInfoResponse;
import com.carecode.domain.user.service.ChildService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 아이 등록·조회·수정·삭제 API. 아이별 예방접종·성장 정보는 health 도메인의 ChildHealthController 가 맡는다. */
@RestController
@RequestMapping("/children")
@RequiredArgsConstructor
@Tag(name = "아이 관리", description = "아이 등록·조회·수정·삭제 API")
public class ChildController {

    private final ChildService childService;

    @PostMapping
    @LogExecutionTime
    @Operation(summary = "아이 등록",
            description = "아이를 등록하고 생년월일 기준 표준 예방접종 일정을 자동 생성")
    public ResponseEntity<ChildInfoResponse> createChild(@Valid @RequestBody ChildCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(childService.createChild(request));
    }

    @GetMapping
    @LogExecutionTime
    @Operation(summary = "내 아이 목록 조회")
    public ResponseEntity<List<ChildInfoResponse>> getMyChildren() {
        return ResponseEntity.ok(childService.getMyChildren());
    }

    @GetMapping("/{childId}")
    @LogExecutionTime
    @Operation(summary = "아이 상세 조회")
    public ResponseEntity<ChildInfoResponse> getChild(@PathVariable Long childId) {
        return ResponseEntity.ok(childService.getChild(childId));
    }

    @PutMapping("/{childId}")
    @LogExecutionTime
    @Operation(summary = "아이 정보 수정")
    public ResponseEntity<ChildInfoResponse> updateChild(@PathVariable Long childId,
                                                         @Valid @RequestBody ChildCreateRequest request) {
        return ResponseEntity.ok(childService.updateChild(childId, request));
    }

    @DeleteMapping("/{childId}")
    @LogExecutionTime
    @Operation(summary = "아이 삭제")
    public ResponseEntity<Void> deleteChild(@PathVariable Long childId) {
        childService.deleteChild(childId);
        return ResponseEntity.noContent().build();
    }
}
