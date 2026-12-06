package com.carecode.core.config;

import com.carecode.core.ratelimit.RateLimitInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

/** 웹 계층 공통 설정. RateLimitInterceptor 는 @Component 로 빈 등록만 되어 있고 인터셉터 체인에는 연결되어 있지 않아 동작하지 않는 상태였다 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final RateLimitInterceptor rateLimitInterceptor;

    @Value("${app.storage.local.root:./uploads}")
    private String storageRoot;

    @Value("${app.storage.public-base-url:/files}")
    private String publicBaseUrl;

    /** 정적으로 열어 두는 하위 디렉터리. 이 밖의 업로드물은 인증·소유권을 거치는 경로로만 나간다. */
    private static final String PUBLIC_SUBDIRECTORY = "profile-images";

    /**
     * 업로드 파일 중 <b>프로필 이미지만</b> 정적 리소스로 서빙한다({@code <img src>} 로 불러가 인증 헤더를 붙일 수 없다).
     *
     * <p>건강기록 첨부 등 나머지는 정적 경로로 열면 안 된다. 인증만 하고 소유권을 확인하지 않아 남의 파일을 받을 수 있으므로,
     * 반드시 소유권을 확인하는 다운로드 경로({@code GET /health/records/{recordId}/attachments/{id}/download})를 거친다.
     * S3 로 전환해도 이 경계는 같다.
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(storageRoot).resolve(PUBLIC_SUBDIRECTORY)
                .toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler(publicBaseUrl + "/" + PUBLIC_SUBDIRECTORY + "/**")
                .addResourceLocations(location)
                .setCachePeriod(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/actuator/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/api-docs/**",
                        "/v3/api-docs/**",
                        "/error",
                        "/favicon.ico"
                );
    }
}
