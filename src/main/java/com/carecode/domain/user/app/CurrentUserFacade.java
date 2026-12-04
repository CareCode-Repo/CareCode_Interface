package com.carecode.domain.user.app;

import com.carecode.core.exception.BusinessException;
import com.carecode.core.exception.CareServiceException;
import com.carecode.core.exception.ErrorCode;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Resolves the authenticated user from SecurityContextHolder and the persistence layer */
@Slf4j
@Component
@RequiredArgsConstructor
public class CurrentUserFacade {

    private final UserRepository userRepository;

    public String requireCurrentUserEmail() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken
                || "anonymousUser".equals(authentication.getName())) {
            throw new CareServiceException("UNAUTHORIZED", "인증 정보가 없습니다. 로그인 후 다시 시도하세요.");
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof UserDetails userDetails) {
            return userDetails.getUsername();
        }
        if (principal instanceof String s) {
            return s;
        }
        return authentication.getName();
    }

    /**
     * 로그인했으면 사용자, 아니면 빈 값. 공개 API 가 "로그인한 사람에게만 덧붙일 정보"
     * (좋아요 여부 등)를 계산할 때 쓴다. 비로그인을 예외로 다루지 않는다.
     */
    public Optional<User> findCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        Object principal = authentication.getPrincipal();
        String email = principal instanceof UserDetails userDetails ? userDetails.getUsername() : authentication.getName();
        if (email == null || "anonymousUser".equals(email)) {
            return Optional.empty();
        }
        return userRepository.findByEmailAndDeletedAtIsNull(email)
                .filter(user -> !Boolean.FALSE.equals(user.getIsActive()));
    }

    /**
     * 로그인한 사용자. 정지된 계정이면 403 으로 거절한다.
     *
     * <p>액세스 토큰은 상태 없이 검증되므로, 정지 직후에도 이미 발급된 토큰(최대 1시간)은
     * 서명상 유효하다. 사용자 API 는 모두 이 메서드로 본인을 찾으므로 여기서 막으면
     * 정지가 바로 효력을 갖는다.
     */
    public User requireCurrentUser() {
        String email = requireCurrentUserEmail();
        User user = userRepository.findByEmailAndDeletedAtIsNull(email)
                .orElseThrow(() -> new CareServiceException("USER_NOT_FOUND", "인증 사용자를 찾을 수 없습니다."));
        if (Boolean.FALSE.equals(user.getIsActive())) {
            throw new BusinessException(ErrorCode.USER_INACTIVE, "비활성화된 계정입니다.");
        }
        return user;
    }

    public String requireCurrentUserId() {
        return requireCurrentUser().getUserId();
    }

    public Long requireCurrentUserDbId() {
        return requireCurrentUser().getId();
    }

    public boolean isAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null
                && authentication.getAuthorities().stream()
                        .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    /**
     * 경로에 실린 사용자 식별자가 로그인한 본인인지 확인하고, 본인이면 엔티티를 돌려준다.
     *
     * <p>경로 변수는 발급된 {@code userId}(문자열)일 수도 있고 DB PK 일 수도 있다.
     * 서비스 계층이 두 형태를 모두 받아 조회하므로 검증도 두 형태를 모두 인정한다.
     *
     * <p>남의 식별자를 넣었을 때 404 가 아니라 403 을 주는 이유는, 404 로 응답하면
     * "그 ID 는 존재하지 않는다"는 정보가 새어 계정 열거에 쓰이기 때문이다.
     */
    public User requireSelf(String pathUserId) {
        User current = requireCurrentUser();
        if (matches(current, pathUserId)) {
            return current;
        }
        log.warn("본인이 아닌 사용자 자원 접근 시도 - 요청자={}, 대상={}", current.getUserId(), pathUserId);
        throw new CareServiceException("FORBIDDEN", "본인의 정보만 조회·변경할 수 있습니다.");
    }

    private boolean matches(User current, String pathUserId) {
        if (pathUserId == null || pathUserId.isBlank()) {
            return false;
        }
        if (pathUserId.equals(current.getUserId())) {
            return true;
        }
        return current.getId() != null && pathUserId.equals(String.valueOf(current.getId()));
    }
}
