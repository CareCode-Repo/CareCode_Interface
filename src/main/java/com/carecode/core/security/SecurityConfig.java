package com.carecode.core.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import com.carecode.core.security.audit.SecurityAuditLogger;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Spring Security 설정 */
@Slf4j
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    /**
     * 스프링 시큐리티 인터페이스로 받는다. 구현({@code CustomUserDetailsService})은 사용자
     * 도메인에 있다 — 자격 증명으로 사용자를 찾는 일은 그 도메인의 규칙이다. 여기서 구현
     * 클래스를 직접 가리키면 보안 설정이 특정 도메인을 알게 된다.
     */
    private final UserDetailsService userDetailsService;
    private final List<String> allowedOrigins;
    private final Environment environment;
    private final SecurityAuditLogger auditLogger;

    /**
     * API 응답용 CSP. 이 서버는 JSON 만 내보내므로 아무것도 불러오지 못하게 막는다.
     * 응답이 어떤 경로로든 문서로 렌더링되더라도(파일 다운로드·오류 페이지) 스크립트가 돌지 않는다.
     */
    static final String API_CSP = "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    /** Swagger UI(비운영 전용)용 CSP. 자체 번들과 인라인 스타일만 허용한다. */
    static final String SWAGGER_CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; connect-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'self'";

    /** 브라우저 기능은 API 응답에 필요 없다. */
    static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=(), usb=(), interest-cohort=()";

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter, 
                         UserDetailsService userDetailsService,
                         Environment environment,
                         SecurityAuditLogger auditLogger,
                         @Value("${app.security.cors.allowed-origins:http://localhost:3000,http://127.0.0.1:3000}") String allowedOrigins) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.userDetailsService = userDetailsService;
        this.environment = environment;
        this.auditLogger = auditLogger;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
    }

    /** 전체 API 체인. 어드민도 동일한 JWT 인증을 사용하고 /api/admin/** 에서 ADMIN 역할로 구분한다 */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            .cors(cors -> cors.configurationSource(request -> {
                CorsConfiguration configuration = new CorsConfiguration();
                configuration.setAllowCredentials(true);
                configuration.setAllowedOriginPatterns(allowedOrigins);
                configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Requested-With", "Accept", "X-API-Version"));
                configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                configuration.setExposedHeaders(List.of("Authorization", "X-Refresh-Token", "X-API-Version", "X-Request-Id"));
                return configuration;
            })) // CORS 활성화
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )
            .userDetailsService(userDetailsService)
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"error\":\"Unauthorized\",\"message\":\"Authentication required\"}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    auditLogger.record(SecurityAuditLogger.Event.ACCESS_DENIED, Map.of("layer", "url"));
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"error\":\"Forbidden\",\"message\":\"Access denied\"}");
                })
            )
            .authorizeHttpRequests(authz -> {
                // 비동기 응답(알림 SSE)이 끝날 때 서블릿 컨테이너가 ASYNC 디스패치를 한 번 더 한다.
                // JWT 필터는 그 디스패치에서 돌지 않아 인증 정보가 비어 있고, 여기서 막으면 이미 커밋된
                // 응답에 401 을 쓰려다 오류 로그만 남는다. 원래 요청에서 이미 인가를 통과했으므로 연다.
                authz.dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll();
                if (!environment.matchesProfiles("prod")) {
                    authz.requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/api-docs/**", "/v3/api-docs/**").permitAll();
                }
                authz
                // 공개 엔드포인트
                .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                // 지표에는 경로별 요청 수·지연·연결 수가 그대로 드러난다. 수집기가 아직 없으므로 관리자만 본다.
                .requestMatchers("/actuator/prometheus").hasRole("ADMIN")
                .requestMatchers("/", "/error", "/favicon.ico").permitAll()
                // 약관·방침은 동의하기 전에 읽어야 하므로 비로그인도 볼 수 있어야 한다.
                .requestMatchers("/legal/**").permitAll()

                // 프로필 이미지는 <img src> 로 불러가므로 인증 헤더를 붙일 수 없다.
                // 파일명이 UUID 라 주소를 모르면 찾을 수 없고, 원래 화면에 노출되는 값이다.
                //
                // 업로드 루트(/files/**) 전체를 열지 않는 이유는 같은 저장소에 건강기록 첨부가
                // 들어 있기 때문이다. 그쪽은 민감정보라 주소만 알면 열리는 상태로 두면 안 되고,
                // 인증을 거치는 별도 다운로드 경로가 필요하다.
                .requestMatchers("/files/profile-images/**").permitAll()
                // 관제 화면(정적 HTML/JS). 껍데기만 공개다 — 데이터는 전부 관리자 토큰으로
                // /api/admin/** 을 부르며, 그쪽이 ADMIN 을 요구한다. 로그인 전에는 아무 수치도
                // 담고 있지 않아 공개해도 노출되는 것이 없다.
                .requestMatchers("/control-plane", "/control-plane/**").permitAll()
                
                // 통합 인증 관련 엔드포인트 (공개 접근)
                .requestMatchers("/auth/login", "/auth/register").permitAll() // 일반 로그인/회원가입
                .requestMatchers("/auth/refresh").permitAll() // 토큰 갱신
                .requestMatchers("/auth/kakao/login").permitAll() // 카카오 로그인
                .requestMatchers("/auth/kakao/login-url").permitAll() // 카카오 로그인 URL 생성
                // 카카오 가입 완료는 로그인한 사용자가 자기 계정에 하는 동작이다(대상은 토큰의 이메일).
                // permitAll 로 두면 JWT 필터 예외와 겹쳐 인증 없이 들어오고, 컨트롤러가 401 을 냈다.
                .requestMatchers("/auth/kakao/complete-registration").authenticated()
                
                // 이메일 인증 관련 엔드포인트 (공개 접근)
                //
                // 주의: 이 규칙은 오랫동안 /users/send-code 등을 가리키고 있었는데, 실제 엔드포인트는
                // AuthController 의 /auth/* 다. 존재하지 않는 경로를 열어두고 진짜 경로는 아래
                // anyRequest().authenticated() 에 걸려 있어서, 가입 전 인증코드 발송과
                // 메일로 받은 인증 링크 클릭이 전부 401 이었다. 경로를 실제 매핑에 맞춘다.
                .requestMatchers(HttpMethod.POST, "/auth/send-code", "/auth/verify-code").permitAll()

                // 관리자 API (ADMIN 권한 필요).
                // /api/** 인증 규칙보다 반드시 먼저 선언해야 한다.
                .requestMatchers("/api/admin/**").hasRole("ADMIN")

                // 공개 API 엔드포인트
                // 대기 기록은 본인 것만 다루므로 인증이 필요하다. 와일드카드보다 먼저 선언한다.
                .requestMatchers("/facilities/waitlist/**").authenticated()
                .requestMatchers(HttpMethod.POST, "/facilities/*/waitlist").authenticated()
                .requestMatchers("/facilities").permitAll()
                .requestMatchers("/facilities/type/**").permitAll()
                .requestMatchers("/facilities/location/**").permitAll()
                .requestMatchers("/facilities/age").permitAll()
                .requestMatchers("/facilities/operating-hours").permitAll()
                .requestMatchers("/facilities/popular").permitAll()
                .requestMatchers("/facilities/new").permitAll()
                .requestMatchers("/facilities/radius").permitAll()
                .requestMatchers("/facilities/statistics").permitAll()
                .requestMatchers("/facilities/*/view").permitAll()
                .requestMatchers(HttpMethod.POST, "/facilities/*/rating").authenticated()
                .requestMatchers("/facilities/*/rating").permitAll()
                // 시설 상세·리뷰·검색·예측은 공공데이터와 공개 리뷰뿐이라 비로그인에도 연다.
                // 프런트는 이 화면들을 로그인 전에도 보여 주는데, 전에는 여기서 401 이 나 빈 화면이었다.
                // GET /facilities/* 는 한 세그먼트라 /facilities/bookings/{id} 같은 예약 경로에는 걸리지 않는다.
                .requestMatchers(HttpMethod.GET, "/facilities/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/facilities/recommend/**").permitAll()
                .requestMatchers(HttpMethod.GET,
                        "/facilities/*/reviews",
                        "/facilities/*/with-reviews",
                        "/facilities/*/admission-forecast",
                        "/facilities/*/popularity",
                        "/facilities/*/waitlist/stats").permitAll()
                .requestMatchers(HttpMethod.POST, "/facilities/search", "/facilities/advanced-search").permitAll()
                
                // 돌봄시설 공공데이터 API — 조회만 공개다.
                //
                // 동기화 트리거가 이 아래에도 있었다. /api/public/care-facilities/** 가 통째로
                // permitAll 이라 누구나 공공데이터 일일 한도를 태우고 DB 에 쓸 수 있었고,
                // 경로마다 hasRole("ADMIN") 을 덧붙여 막아 두었다. 그 경로들은 어드민 동기화
                // (POST /api/admin/public-data/facilities/sync) 와 시설 조회(/facilities)의
                // 중복이어서 삭제했고, 덧붙였던 예외도 함께 지웠다.
                // 입구가 하나면 보안 설정도 한 군데서 끝난다.
                
                // 병원 조회는 로그인 전에도 보여야 한다. 실제 경로가 /health/hospitals/** 라
                // 아래 /health/** 규칙보다 먼저 선언해야 한다.
                .requestMatchers(HttpMethod.GET, "/health/hospitals").permitAll()
                .requestMatchers(HttpMethod.GET, "/health/hospitals/nearby").permitAll()
                .requestMatchers(HttpMethod.GET, "/health/hospitals/popular").permitAll()
                .requestMatchers(HttpMethod.GET, "/health/hospitals/type/*").permitAll()
                // "내가 찜한 병원" 은 개인 목록이다. 경로가 한 세그먼트라 바로 아래
                // /health/hospitals/* 와일드카드에 먼저 걸리므로 그보다 앞에 선언해야 한다.
                // (병원 상세 /health/hospitals/{id} 와 같은 모양이라 눈에 잘 띄지 않는다.)
                .requestMatchers(HttpMethod.GET, "/health/hospitals/likes").authenticated()
                .requestMatchers(HttpMethod.GET, "/health/hospitals/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/health/hospitals/*/reviews").permitAll()
                .requestMatchers(HttpMethod.GET, "/health/hospitals/*/likes").permitAll()
                // 좋아요 여부는 "내" 상태라 로그인이 필요하다.
                .requestMatchers("/health/hospitals/*/like-status").authenticated()

                // 건강 API: 인증된 사용자만 (소유권은 서비스 계층에서 검증)
                .requestMatchers("/health/**").authenticated()
                
                // 지원금 신청 링크는 비로그인에도 열어야 한다.
                //
                // /policies/* 는 한 세그먼트만 잡아서 /policies/{id}/apply 는 매칭되지 않고
                // anyRequest().authenticated() 에 걸렸다. 컨트롤러는 비로그인 클릭을 집계하도록
                // 써 있는데(인증 실패를 삼키고 null 로 집계) 필터가 먼저 401 을 돌려주고 있었다.
                // 정책 상세는 공개이고 프런트가 그 화면에 "신청하기" 를 띄우므로, 로그인하지 않은
                // 방문자는 그 버튼에서 401 을 만났다. 전환율이 이 서비스의 핵심 지표인데 비로그인
                // 클릭은 한 건도 집계되지 않았다.
                .requestMatchers(HttpMethod.GET, "/policies/*/apply").permitAll()

                // 정책 API: 개인화·북마크는 인증 필요, 나머지 조회는 공개 아래 /policies/* 와일드카드보다 먼저 선언해야 적용된다.
                .requestMatchers("/policies/recommendations").authenticated()
                .requestMatchers("/policies/missed-benefits").authenticated()
                .requestMatchers("/policies/regional-comparison").authenticated()
                .requestMatchers(HttpMethod.POST, "/policies/*/amount-reports").authenticated()
                .requestMatchers("/policies/bookmarks").authenticated()
                .requestMatchers("/policies/*/bookmarks").authenticated()
                .requestMatchers("/policies").permitAll()
                .requestMatchers("/policies/search").permitAll()
                .requestMatchers("/policies/categories").permitAll()
                .requestMatchers("/policies/*").permitAll()
                .requestMatchers("/policies/statistics").permitAll()
                
                // CORS preflight 요청 허용
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                
                // 커뮤니티 API - 조회는 공개, 작성/수정/삭제는 인증 필요
                .requestMatchers(HttpMethod.GET, "/community/posts").permitAll() // 게시글 목록 조회
                // "내가 좋아요/북마크한 글" 은 개인 목록이다. 경로가 한 세그먼트라
                // 아래 게시글 상세 와일드카드에 먼저 걸리므로 그보다 앞에 선언한다.
                // (현재는 컨트롤러가 현재 사용자를 다시 확인해 401 을 내지만,
                //  나중에 userId 파라미터를 받도록 바뀌면 그대로 남의 목록이 열린다.)
                .requestMatchers(HttpMethod.GET, "/community/posts/liked").authenticated()
                .requestMatchers(HttpMethod.GET, "/community/posts/bookmarked").authenticated()
                .requestMatchers(HttpMethod.GET, "/community/posts/*").permitAll() // 게시글 상세 조회
                .requestMatchers(HttpMethod.GET, "/community/search").permitAll() // 게시글 검색
                .requestMatchers(HttpMethod.GET, "/community/popular").permitAll() // 인기 게시글
                .requestMatchers(HttpMethod.GET, "/community/latest").permitAll() // 최신 게시글
                .requestMatchers(HttpMethod.GET, "/community/posts/*/comments").permitAll() // 댓글 조회
                .requestMatchers(HttpMethod.GET, "/community/tags").permitAll() // 태그 목록
                .requestMatchers(HttpMethod.GET, "/community/tags/**").permitAll() // 태그 관련 조회
                .requestMatchers(HttpMethod.GET, "/community/search/all").permitAll() // 전체 검색
                .requestMatchers(HttpMethod.GET, "/community/popular/limit").permitAll() // 제한된 인기 게시글
                .requestMatchers(HttpMethod.GET, "/community/latest/limit").permitAll() // 제한된 최신 게시글
                
                // 인증이 필요한 API 엔드포인트 (로그인/회원가입 제외)
                .requestMatchers("/auth/user/**").authenticated()
                .requestMatchers("/auth/logout").authenticated()
                // /users/** 는 전부 "본인 계정" API 다. 남의 계정을 다루는 관리 기능은
                // /api/admin/users 로 옮겼으므로 여기에는 인증만 요구하면 충분하다.
                .requestMatchers("/users/**").authenticated()
                .requestMatchers("/children/**").authenticated()
                .requestMatchers("/chatbot/**").authenticated()
                .requestMatchers("/api/**").authenticated()
                .requestMatchers("/facilities/*/bookings/**").authenticated()
                .requestMatchers("/community/comments/**").authenticated()
                // 알림 열기는 비로그인에도 열어 둔다. 푸시·메일 링크를 눌렀을 때 로그인이 만료돼
                // 있으면 딥링크가 통째로 실패한다. 응답은 쿼리 파라미터로 만든 딥링크로의 302 뿐이고
                // 알림 내용을 돌려주지 않는다. 읽음 표시는 본인 알림일 때만 남긴다.
                // (알림 ID 의 존재 여부는 404 로 드러난다 — 내용·수신자는 알 수 없다.)
                .requestMatchers(HttpMethod.GET, "/notifications/*/open").permitAll()
                .requestMatchers("/notifications/**").authenticated()
                
                // 기타 모든 요청은 인증 필요
                .anyRequest().authenticated();
            })
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            // 기본 헤더(X-Content-Type-Options: nosniff, Cache-Control: no-store 등)는 그대로 두고 더한다.
            .headers(headers -> {
                RequestMatcher swagger = new OrRequestMatcher(
                        PathPatternRequestMatcher.withDefaults().matcher("/swagger-ui/**"),
                        PathPatternRequestMatcher.withDefaults().matcher("/swagger-ui.html"));
                headers
                    // 예전에는 H2 콘솔 때문에 sameOrigin 이었다. H2 콘솔은 없다.
                    .frameOptions(frameOptions -> frameOptions.deny())
                    // HTTPS 요청에만 붙는다(프록시 뒤에서는 X-Forwarded-Proto 로 판단). 1년.
                    .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31_536_000))
                    .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                    .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", PERMISSIONS_POLICY))
                    .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Opener-Policy", "same-origin"))
                    .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(new NegatedRequestMatcher(swagger),
                            new StaticHeadersWriter("Content-Security-Policy", API_CSP)))
                    .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(swagger,
                            new StaticHeadersWriter("Content-Security-Policy", SWAGGER_CSP)));
            });
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** @Component 로 선언된 필터는 Boot 가 서블릿 컨테이너에 자동 등록한다. */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> disableJwtFilterAutoRegistration(
            JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
} 