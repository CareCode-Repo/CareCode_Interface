package com.carecode.domain.admin.controller;

import com.carecode.core.handler.ApiSuccess;
import com.carecode.domain.admin.dto.AdminUserResponse;
import com.carecode.domain.admin.dto.AdminUserUpdateRequest;
import com.carecode.domain.user.dto.response.UserDto;
import com.carecode.domain.user.dto.response.UserStatsResponse;
import com.carecode.domain.admin.service.AdminUserService;
import com.carecode.domain.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 어드민 사용자 관리 API.
 *
 * <p>접근 제어를 이중으로 건다: SecurityConfig 의 {@code /api/admin/**} URL 규칙과 클래스 레벨
 * {@code @PreAuthorize}. URL 규칙 하나에만 의존하면 경로 변경이나 앞선 매처 때문에 조용히 열릴 수 있다.
 */
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "어드민 - 사용자", description = "관리자 전용 사용자 관리 API")
public class AdminUserController {

    private final AdminUserService adminUserService;
    private final UserService userService;

    @GetMapping
    @Operation(summary = "사용자 목록 조회")
    public ResponseEntity<Page<AdminUserResponse>> list(
            @PageableDefault(size = 50, sort = "createdAt") Pageable pageable) {
        return ResponseEntity.ok(adminUserService.list(pageable));
    }

    @GetMapping("/statistics")
    @Operation(summary = "사용자 통계 조회")
    public ResponseEntity<UserStatsResponse> statistics() {
        return ResponseEntity.ok(userService.getUserStatistics());
    }

    @GetMapping("/search")
    @Operation(summary = "사용자 검색", description = "이름 또는 이메일 키워드로 검색")
    public ResponseEntity<List<UserDto>> search(@RequestParam String keyword,
                                                @RequestParam(required = false) String type) {
        List<UserDto> users = (type != null && !type.isEmpty())
                ? userService.searchUsers(keyword, type)
                : userService.searchUsers(keyword);
        return ResponseEntity.ok(users);
    }

    @GetMapping("/active")
    @Operation(summary = "활성 사용자 목록")
    public ResponseEntity<List<UserDto>> activeUsers() {
        return ResponseEntity.ok(userService.getActiveUsers());
    }

    @GetMapping("/verified")
    @Operation(summary = "이메일 인증 완료 사용자 목록")
    public ResponseEntity<List<UserDto>> verifiedUsers() {
        return ResponseEntity.ok(userService.getVerifiedUsers());
    }

    @GetMapping("/recently-active")
    @Operation(summary = "최근 활동 사용자 목록")
    public ResponseEntity<List<UserDto>> recentlyActiveUsers() {
        return ResponseEntity.ok(userService.getRecentlyActiveUsers());
    }

    @GetMapping("/by-type/{userType}")
    @Operation(summary = "사용자 유형별 조회")
    public ResponseEntity<List<UserDto>> usersByType(@PathVariable String userType) {
        return ResponseEntity.ok(userService.getUsersByType(userType));
    }

    @GetMapping("/by-region/{region}")
    @Operation(summary = "지역별 사용자 조회")
    public ResponseEntity<List<UserDto>> usersByRegion(@PathVariable String region) {
        return ResponseEntity.ok(userService.getUsersByRegion(region));
    }

    @GetMapping("/{id}")
    @Operation(summary = "사용자 상세 조회")
    public ResponseEntity<AdminUserResponse> detail(@PathVariable Long id) {
        return ResponseEntity.ok(adminUserService.detail(id));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "사용자 정보 수정", description = "이름·연락처·역할·활성 상태만 변경할 수 있습니다")
    public ResponseEntity<AdminUserResponse> update(@PathVariable Long id,
                                                    @Valid @RequestBody AdminUserUpdateRequest request) {
        return ResponseEntity.ok(adminUserService.update(id, request));
    }

    @PutMapping("/{id}/role")
    @Operation(summary = "사용자 역할 변경", description = "PARENT / ADMIN 등 역할을 변경합니다")
    public ResponseEntity<ApiSuccess> updateRole(@PathVariable Long id,
                                                 @RequestBody Map<String, String> request) {
        String newRole = request.get("role");
        if (newRole == null || newRole.trim().isEmpty()) {
            throw new IllegalArgumentException("역할은 필수입니다");
        }
        userService.updateUserRole(id, newRole.trim());
        return ResponseEntity.ok(ApiSuccess.of("사용자 역할이 변경되었습니다"));
    }

    @PutMapping("/{id}/activate")
    @Operation(summary = "사용자 활성화", description = "비활성화된 사용자를 다시 활성화합니다")
    public ResponseEntity<ApiSuccess> activate(@PathVariable Long id) {
        userService.activateUser(String.valueOf(id));
        return ResponseEntity.ok(ApiSuccess.of("사용자가 활성화되었습니다"));
    }

    @PutMapping("/{id}/reactivate")
    @Operation(summary = "탈퇴 계정 복구",
            description = "소프트 삭제된 계정을 복구합니다. 탈퇴한 본인은 로그인할 수 없으므로 관리자만 수행할 수 있습니다")
    public ResponseEntity<ApiSuccess> reactivate(@PathVariable Long id) {
        userService.reactivateUser(String.valueOf(id));
        return ResponseEntity.ok(ApiSuccess.of("계정이 복구되었습니다"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "사용자 탈퇴 처리",
            description = "물리 삭제하지 않고 개인 식별 정보를 파기한 뒤 비활성화합니다. 본인 탈퇴와 같은 처리입니다")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        adminUserService.withdraw(id);
        return ResponseEntity.noContent().build();
    }
}
