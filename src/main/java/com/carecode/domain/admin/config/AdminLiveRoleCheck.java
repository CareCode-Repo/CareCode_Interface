package com.carecode.domain.admin.config;

import com.carecode.core.exception.BusinessException;
import com.carecode.core.exception.ErrorCode;
import com.carecode.domain.user.app.CurrentUserFacade;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.entity.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 관리 API 는 토큰의 역할이 아니라 지금 DB 의 역할로 다시 확인한다.
 *
 * <p>액세스 토큰은 상태 없이 검증되고 역할이 토큰 안에 들어 있다. 관리자를 강등·정지해도 이미 받은
 * 토큰(최대 1시간)에는 ROLE_ADMIN 이 남아 있어, 그동안 관리 API 를 계속 쓸 수 있었다. 리프레시 토큰
 * 폐기만으로는 그 1시간을 막지 못한다. 관리 API 는 요청이 적고 피해가 크므로 요청마다 한 번 조회한다.
 */
@Configuration
@RequiredArgsConstructor
public class AdminLiveRoleCheck implements WebMvcConfigurer, HandlerInterceptor {

    private final CurrentUserFacade currentUserFacade;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/admin/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 정지된 계정은 requireCurrentUser 가 USER_INACTIVE 로 거절한다.
        User user = currentUserFacade.requireCurrentUser();
        if (user.getRole() != UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "관리자 권한이 없습니다.");
        }
        return true;
    }
}
