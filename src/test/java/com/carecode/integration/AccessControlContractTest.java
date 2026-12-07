package com.carecode.integration;

import com.carecode.CareCodeApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 어떤 경로가 로그인 없이 열려 있고 어떤 경로가 막혀 있어야 하는지를 코드로 고정한다.
 *
 * <p>SecurityConfig 는 선언 순서에 따라 앞선 규칙이 뒤를 덮는다. 실제로 병원 공개 규칙이
 * 존재하지 않는 {@code /hospitals/**} 에 걸려 있고 앞선 {@code /health/**} 가 전부 잡아
 * 병원 조회가 통째로 로그인 필수였는데, 규칙 자체는 멀쩡해 보여서 아무도 눈치채지 못했다.
 * 클래스 레벨 {@code @PreAuthorize} 가 URL 규칙을 덮는 경우도 마찬가지다.
 *
 * <p>그래서 규칙을 읽는 대신 실제 응답 코드를 확인한다.
 */
@SpringBootTest(
        classes = CareCodeApplication.class,
        properties = {
                "spring.autoconfigure.exclude=org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
                        + "org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration,"
                        + "org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration",
                "spring.cache.type=none",
                "spring.datasource.url=jdbc:h2:mem:carecode_acl;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.flyway.enabled=false",
                "jwt.secret=testJwtSecretKeyForAccessControlTestMustBe256BitsLong0123456789",
                "springdoc.api-docs.enabled=false",
                "springdoc.swagger-ui.enabled=false",
                "public.data.api.key=dummy",
                "KAKAO_CLIENT_ID=dummy-kakao-client",
                "KAKAO_CLIENT_SECRET=dummy-kakao-secret",
                "MAIL_USERNAME=dummy",
                "MAIL_PASSWORD=dummy"
        }
)
@AutoConfigureMockMvc
@DisplayName("접근제어 계약")
class AccessControlContractTest {

    @MockitoBean
    RedisConnectionFactory redisConnectionFactory;

    @MockitoBean
    StringRedisTemplate stringRedisTemplate;

    @MockitoBean
    JavaMailSender javaMailSender;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    com.carecode.domain.user.service.JwtService jwtService;

    @org.junit.jupiter.api.Test
    @DisplayName("모든 응답에 보안 헤더가 붙는다")
    void securityHeaders() throws Exception {
        MvcResult result = mockMvc.perform(get("/policies").secure(true)).andReturn();
        var response = result.getResponse();

        assertThat(response.getHeader("Content-Security-Policy")).contains("default-src 'none'").contains("frame-ancestors 'none'");
        assertThat(response.getHeader("Strict-Transport-Security")).contains("max-age=31536000").contains("includeSubDomains");
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("strict-origin-when-cross-origin");
        assertThat(response.getHeader("Permissions-Policy")).contains("camera=()");
    }

    /**
     * 로그인 전에도 보여야 하는 경로.
     *
     * <p>여기서 확인하는 건 인가지 응답 내용이 아니다. 데이터가 없어 404 가 나올 수는 있어도
     * 인증을 요구해서는 안 된다.
     */
    @ParameterizedTest(name = "{0} 은 로그인 없이 열려 있다")
    @ValueSource(strings = {
            "/actuator/health",
            // 동의하기 전에 읽어야 하는 문서
            "/legal/privacy-policy",
            "/legal/terms",
            "/legal/version",
            // 둘러보기 단계에서 보여줘야 가입 전환이 생긴다
            "/policies",
            "/policies/categories",
            "/policies/statistics",
            "/facilities",
            "/facilities/popular",
            "/facilities/statistics",
            "/health/hospitals",
            "/health/hospitals/popular",
            "/health/hospitals/statistics",
            "/community/posts",
            "/community/tags"
    })
    void publicPathsDoNotRequireLogin(String path) throws Exception {
        MvcResult result = mockMvc.perform(get(path)).andReturn();

        assertThat(result.getResponse().getStatus())
                .as("%s 는 비로그인 접근이 가능해야 한다", path)
                .isNotIn(401, 403);
    }

    /** 남의 개인정보가 걸린 경로. 뚫리면 그대로 사고다. */
    @ParameterizedTest(name = "{0} 은 로그인이 필요하다")
    @ValueSource(strings = {
            "/policies/recommendations",
            "/policies/missed-benefits",
            "/policies/regional-comparison",
            "/policies/bookmarks",
            "/health/records/user/1",
            "/health/statistics",
            // 좋아요 "여부" 는 내 상태라 공개 조회와 구분해야 한다
            "/health/hospitals/1/like-status",
            // "내가 찜한 병원" 목록. 경로가 한 세그먼트라 /health/hospitals/* 와일드카드에
            // 먼저 걸려 공개로 선언돼 있었다. 병원 상세와 모양이 같아 눈에 띄지 않는다.
            "/health/hospitals/likes",
            // 같은 모양의 문제. 게시글 상세(/community/posts/*)에 먹히고 있었다.
            "/community/posts/liked",
            "/community/posts/bookmarked",
            "/notifications",
            "/auth/user/profile",
            // 본인 계정 API. 로그인 없이 열리면 남의 프로필이 그대로 노출된다
            "/users/profile",
            "/users/me",
            // 관리 API 는 비로그인부터 막힌다
            "/api/admin/users",
            "/api/admin/users/statistics",
            // 경로별 요청 수·지연이 드러나는 운영 지표
            "/actuator/prometheus"
    })
    void protectedPathsRequireLogin(String path) throws Exception {
        MvcResult result = mockMvc.perform(get(path)).andReturn();

        assertThat(result.getResponse().getStatus())
                .as("%s 는 인증을 요구해야 한다", path)
                .isEqualTo(401);
    }

    /**
     * 가입 흐름에서 로그인 전에 호출되는 POST 경로.
     *
     * <p>이 규칙은 오랫동안 존재하지 않는 {@code /users/send-code} 를 가리키고 있었다.
     * 실제 매핑인 {@code /auth/send-code} 는 화이트리스트에 없어 {@code anyRequest().authenticated()}
     * 에 걸렸고, 그 결과 "가입하려면 먼저 로그인해야 하는" 상태였다.
     * 메일로 받은 인증 링크({@code GET /auth/verify}) 역시 같은 이유로 401 이었다.
     */
    @ParameterizedTest(name = "{0} 은 가입 전에 호출할 수 있어야 한다")
    @ValueSource(strings = {"/auth/send-code", "/auth/verify-code"})
    void signupFlowPostPathsDoNotRequireLogin(String path) throws Exception {
        MvcResult result = mockMvc.perform(post(path)).andReturn();

        // 파라미터가 없어 400 이 날 수는 있어도, 인증을 요구해서는 안 된다.
        assertThat(result.getResponse().getStatus())
                .as("%s 는 비로그인 접근이 가능해야 한다", path)
                .isNotIn(401, 403);
    }

    /**
     * 권한 상승 회귀 방지.
     *
     * <p>{@code PUT /users/{id}/role} 은 클래스 제약이 {@code isAuthenticated()} 뿐이어서,
     * 가입만 하면 누구나 자신을 ADMIN 으로 올리고 {@code /api/admin/**} 전체를 열 수 있었다.
     * 해당 매핑은 삭제했고, 역할 변경은 관리자 전용 경로로만 남겼다.
     */
    @ParameterizedTest(name = "{0} 매핑은 더 이상 존재하지 않는다")
    @ValueSource(strings = {
            "/users/1/role",
            "/users/1/activate",
            "/users/1/reactivate",
            // 아래 셋은 권한 상승이 아니라 "경로에 남의 ID 를 넣을 수 있는 것처럼 보이던"
            // 구 경로다(본인 확인은 들어가 있었다). 대체 경로는 /users/me/* 이고
            // 프런트는 그쪽만 쓴다. 이슈 #91
            "/users/1/location",
            "/users/1/profile-image",
            "/users/1/deactivate"
    })
    @WithMockUser(username = "attacker@example.com", roles = "PARENT")
    void privilegedMappingsRemovedFromUserApi(String path) throws Exception {
        MvcResult result = mockMvc.perform(
                put(path).contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andReturn();

        assertThat(result.getResponse().getStatus())
                .as("%s 는 매핑이 없어야 한다 (404/405)", path)
                .isIn(404, 405);
    }

    /**
     * 회원 탈퇴 구 경로도 사라졌다.
     *
     * <p>{@code DELETE /users/{userId}} 는 본인 확인이 들어가 있었지만, 경로에 남의 ID 를 넣을
     * 수 있는 것처럼 보였다. 탈퇴는 {@code DELETE /users/me} 하나로만 받는다. 이슈 #91
     */
    @Test
    @DisplayName("DELETE /users/{userId} 구 경로는 사라졌다")
    @WithMockUser(username = "member@example.com", roles = "PARENT")
    void legacyAccountDeletionPathRemoved() throws Exception {
        assertThat(mockMvc.perform(delete("/users/1")).andReturn().getResponse().getStatus())
                .as("구 경로는 매핑이 없어야 한다 (404/405)")
                .isIn(404, 405);
    }

    /**
     * 공공데이터 동기화는 외부 API 한도를 태우고 DB 에 쓴다. 공개로 두면 누구나 실행할 수 있다.
     *
     * <p>한때 같은 동기화가 {@code /api/public/care-facilities/**}(통째로 permitAll) 아래에도
     * 있었고, 그중 하나는 GET 이라 브라우저 접속이나 크롤러만으로 실행됐다. 그 중복 경로는
     * 삭제했고(아래 {@code duplicateMappingsRemoved}), 남은 입구는 어드민 경로 하나뿐이다.
     */
    @Test
    @DisplayName("공공데이터 동기화는 비로그인으로 실행할 수 없다")
    void publicDataSyncIsNotOpen() throws Exception {
        assertThat(mockMvc.perform(post("/api/admin/public-data/facilities/sync")).andReturn()
                .getResponse().getStatus())
                .as("POST 동기화가 열려 있으면 안 된다")
                .isIn(401, 403);
    }

    @Test
    @DisplayName("일반 회원도 공공데이터 동기화를 실행할 수 없다")
    @WithMockUser(username = "member@example.com", roles = "PARENT")
    void publicDataSyncRequiresAdmin() throws Exception {
        assertThat(mockMvc.perform(post("/api/admin/public-data/facilities/sync")).andReturn()
                .getResponse().getStatus()).isEqualTo(403);
    }

    /** 시설 조회는 계속 공개여야 한다. 위 제한이 조회까지 막으면 안 된다. */
    @ParameterizedTest(name = "{0} 은 여전히 공개다")
    @ValueSource(strings = {
            "/facilities",
            "/facilities/statistics"
    })
    void publicDataReadStaysOpen(String path) throws Exception {
        assertThat(mockMvc.perform(get(path)).andReturn().getResponse().getStatus())
                .isNotIn(401, 403);
    }

    /**
     * 같은 일을 하는 입구가 여러 개면 보안 설정도 그만큼 중복된다. 실제로 동기화 입구가 둘이어서
     * 한쪽만 ADMIN 으로 잠겨 있었다.
     *
     * <p>삭제한 중복 경로가 다시 생기면(복사·붙여넣기로 되살아나기 쉽다) 여기서 걸린다.
     * 괄호 안은 같은 일을 하는, 남겨 둔 경로다.
     */
    @ParameterizedTest(name = "{0} 매핑은 더 이상 존재하지 않는다")
    @ValueSource(strings = {
            // → POST /api/admin/public-data/facilities/sync
            "/api/public/care-facilities/sync-all",
            "/api/public/care-facilities/swagger/sync",
            // → GET /facilities, GET /facilities/statistics
            "/api/public/care-facilities/swagger/db-facilities",
            "/api/public/care-facilities/swagger/stats",
            // → GET /notifications/preferences, GET /notifications/stats
            "/notifications/settings/user-1",
            "/notifications/statistics/user-1",
            // → GET /children (목록을 받아 화면에서 고른다). 서버가 1~3개짜리 목록을
            //   걸러 주던 경로들이고, 필수 userId 파라미터를 받아서 무시하고 있었다.
            "/health/children/age-range?userId=1&minAge=0&maxAge=5",
            "/health/children/gender?userId=1&gender=FEMALE",
            "/health/children/special-needs?userId=1",
            "/health/children/search?userId=1&name=아",
            // → GET /health/records/type (같은 데이터), GET /children/{id}/vaccinations 와
            //   GET /children/{id}/timeline (진짜 일정). "스케줄" 이라는 이름과 달리 기록
            //   목록을 돌려주고 있었다.
            "/health/vaccines/schedule?childId=1",
            "/health/checkups/schedule?childId=1"
    })
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    void duplicateMappingsRemoved(String path) throws Exception {
        MvcResult result = mockMvc.perform(get(path)).andReturn();

        assertThat(result.getResponse().getStatus())
                .as("%s 는 매핑이 없어야 한다 (404/405)", path)
                .isIn(404, 405);
    }

    /**
     * 전환 집계 링크는 비로그인에도 열려 있어야 한다.
     *
     * <p>{@code /policies/*} 는 한 세그먼트만 잡아 {@code /policies/{id}/apply} 가
     * {@code anyRequest().authenticated()} 에 걸려 있었다. 컨트롤러는 비로그인 클릭을
     * 집계하도록 써 있었는데 필터가 먼저 401 을 돌려줬고, 정책 상세가 공개라 <b>로그인하지 않은
     * 방문자는 "신청하기" 에서 401 을 만났다.</b> 전환율이 핵심 지표인데 비로그인 클릭은 한 건도
     * 집계되지 않았다.
     *
     * <p>404(없는 id)는 괜찮다. 여기서 보는 것은 "인증 때문에 막히지 않는가" 다.
     */
    @ParameterizedTest(name = "{0} 은 비로그인으로도 집계된다")
    @ValueSource(strings = {
            "/policies/1/apply",
            "/notifications/1/open"
    })
    void conversionLinksAreOpenToAnonymous(String path) throws Exception {
        assertThat(mockMvc.perform(get(path)).andReturn().getResponse().getStatus())
                .as("%s 가 401 이면 비로그인 클릭이 집계되지 않는다", path)
                .isNotIn(401, 403);
    }

    /** 버전 필터가 실제 필터 체인에 걸려 있는지. 단위 테스트만으로는 등록 누락을 모른다. */
    @Test
    @DisplayName("응답에 API 버전 헤더가 붙고, 모르는 버전은 400 이다")
    void apiVersionHeader() throws Exception {
        MvcResult ok = mockMvc.perform(get("/facilities")).andReturn();
        assertThat(ok.getResponse().getHeader("X-API-Version")).isEqualTo("1");

        MvcResult unsupported = mockMvc.perform(get("/facilities").header("X-API-Version", "9")).andReturn();
        assertThat(unsupported.getResponse().getStatus()).isEqualTo(400);
    }

    /** 사용자 목록·검색은 전체 회원 개인정보다. 로그인만 했다고 열리면 안 된다. */
    @ParameterizedTest(name = "{0} 은 일반 회원에게 403 이다")
    @ValueSource(strings = {
            "/api/admin/users",
            "/api/admin/users/statistics",
            "/api/admin/users/search?keyword=a",
            "/api/admin/users/active",
            "/api/admin/users/verified",
            "/api/admin/users/by-region/서울"
    })
    @WithMockUser(username = "member@example.com", roles = "PARENT")
    void adminQueriesRejectNonAdmin(String path) throws Exception {
        MvcResult result = mockMvc.perform(get(path)).andReturn();

        assertThat(result.getResponse().getStatus())
                .as("%s 는 ADMIN 이 아니면 막혀야 한다", path)
                .isEqualTo(403);
    }

    /**
     * 토큰 종류 혼동 회귀 방지.
     *
     * <p>{@code /auth/refresh} 는 서명·만료만 보는 {@code validateToken} 을 쓰고 있었다.
     * 그 검증은 Access Token 도 통과시키고, 서버 세션 저장소를 쓰지 않는 기본 설정
     * ({@code jwt.refresh-token.store=none}) 에서는 뒤따르는 등록 여부 확인도 항상 참이라,
     * 탈취한 1시간짜리 Access Token 을 30일짜리 Refresh Token 으로 바꿀 수 있었다.
     */
    @Test
    @DisplayName("Access Token 으로는 토큰을 갱신할 수 없다")
    void accessTokenCannotBeUsedToRefresh() throws Exception {
        String accessToken = jwtService.generateAccessToken("u-1", "victim@example.com", "PARENT");

        MvcResult result = mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + accessToken + "\"}"))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("Refresh Token 은 갱신 경로에서 토큰 종류 검증을 통과한다")
    void refreshTokenPassesTypeCheck() throws Exception {
        String refreshToken = jwtService.generateRefreshToken("u-1", "victim@example.com");

        MvcResult result = mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andReturn();

        // 해당 사용자가 DB 에 없으므로 최종 응답은 404 다. 중요한 건 "토큰 종류 때문에 401" 이
        // 아니라는 점이다. 여기까지 왔다는 것은 종류 검증을 통과했다는 뜻이다.
        assertThat(result.getResponse().getStatus())
                .as("정상 Refresh Token 이 종류 검증에서 막히면 안 된다")
                .isNotEqualTo(401);
    }

    @Test
    @DisplayName("일반 회원은 관리자 경로로도 역할을 바꿀 수 없다")
    void nonAdminCannotEscalateThroughAdminPath() throws Exception {
        MvcResult result = mockMvc.perform(put("/api/admin/users/1/role")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .user("member@example.com").roles("PARENT")))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
    }
}
