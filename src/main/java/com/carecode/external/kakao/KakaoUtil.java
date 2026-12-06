package com.carecode.external.kakao;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** 카카오 OAuth2 <strong>authorization_code</strong> 토큰 교환 및 프로필 조회 */
@Component
@Slf4j
@RequiredArgsConstructor
public class KakaoUtil {

    /** 공용 빈(RestTemplateConfig: 연결 5초·응답 30초, 호스트별 서킷브레이커 — 카카오 장애가 이어지면 기다리지 않고 바로 실패한다). 예전에는 호출마다 타임아웃 없는 new RestTemplate() 을 써서, 카카오가 느리면 로그인 스레드가 무기한 대기했다. */
    private final RestTemplate restTemplate;

    @Value("${spring.security.oauth2.client.registration.kakao.client-id}") 
    private String clientId;
    
    @Value("${spring.security.oauth2.client.registration.kakao.client-secret}") 
    private String clientSecret;
    
    @Value("${kakao.redirect-uri}")
    private String redirectUri;
    
    // serverPort/serverAddress 필드가 있었으나 어디에서도 쓰이지 않았다.
    // 특히 serverAddress 의 기본값에 운영 IP 가 박혀 있었고, server.address 는 원래
    // "서버가 바인딩할 주소"를 뜻하는 Boot 표준 속성이라 용도도 맞지 않았다.
    // 카카오 리다이렉트 주소는 kakao.redirect-uri 하나로 관리한다.

    // ObjectMapper 설정 - 알 수 없는 필드 무시
    private final ObjectMapper objectMapper = JsonMapper.builder()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        // Jackson 3 기본값은 빠진 원시 타입 필드를 오류로 본다. 카카오 응답은 항목이 자주 빠진다.
        .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
        .build();

    /** 카카오 로그인 동의 화면 URL (프론트 리다이렉트용). #redirectUri는 카카오 개발자 콘솔에 등록된 값과 동일해야 합니다. */
    public String buildAuthorizationUrl() {
        try {
            return String.format(
                    "https://kauth.kakao.com/oauth/authorize?client_id=%s&redirect_uri=%s&response_type=code",
                    URLEncoder.encode(clientId, StandardCharsets.UTF_8),
                    URLEncoder.encode(redirectUri, StandardCharsets.UTF_8)
            );
        } catch (Exception e) {
            throw new IllegalStateException("카카오 인증 URL 생성 실패", e);
        }
    }

    // 카카오 액세스 토큰 요청
    public KakaoOAuthToken requestToken(String accessCode) {
        if (accessCode == null || accessCode.trim().isEmpty()) {
            throw new IllegalArgumentException("인증 코드가 비어있습니다.");
        }
        
        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-type", "application/x-www-form-urlencoded;charset=utf-8");

        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("grant_type", "authorization_code");
        params.add("client_id", clientId);
        params.add("client_secret", clientSecret);
        params.add("redirect_uri", redirectUri);
        params.add("code", accessCode);

        HttpEntity<MultiValueMap<String, String>> kakaoTokenRequest = new HttpEntity<>(params, headers);

        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    "https://kauth.kakao.com/oauth/token", 
                    HttpMethod.POST, 
                    kakaoTokenRequest, 
                    String.class
            );
            
            if (!response.getStatusCode().is2xxSuccessful()) {
                String errorBody = response.getBody();

                if (errorBody != null && errorBody.contains("invalid_grant")) {
                    throw new RuntimeException("인증 코드가 유효하지 않습니다. 새로운 인증 코드를 사용해주세요.");
                } else if (errorBody != null && errorBody.contains("KOE320")) {
                    throw new RuntimeException("인증 코드를 찾을 수 없습니다. 새로운 인증 코드를 사용해주세요.");
                } else {
                    throw new RuntimeException("카카오 토큰 요청 실패: " + response.getStatusCode() + " - " + errorBody);
                }
            }

            KakaoOAuthToken oAuthToken = objectMapper.readValue(response.getBody(), KakaoOAuthToken.class);
            
            if (oAuthToken.getAccess_token() == null || oAuthToken.getAccess_token().trim().isEmpty()) {
                throw new RuntimeException("카카오 액세스 토큰이 비어있습니다.");
            }
            
            return oAuthToken;
            
        } catch (RestClientException e) {
            log.error("카카오 토큰 요청 중 네트워크 오류: {}", e.getMessage());
            throw new RuntimeException("카카오 서버 연결 실패: " + e.getMessage());
        } catch (JacksonException e) {
            log.error("카카오 토큰 응답 파싱 오류: {}", e.getMessage());
            throw new RuntimeException("카카오 토큰 응답 파싱 실패: " + e.getMessage());
        } catch (Exception e) {
            log.error("카카오 토큰 요청 중 예상치 못한 오류: {}", e.getMessage());
            throw new RuntimeException("카카오 토큰 요청 실패: " + e.getMessage());
        }
    }

    // 카카오 사용자 프로필 요청
    public KakaoProfile requestProfile(KakaoOAuthToken oAuthToken) {
        if (oAuthToken == null || oAuthToken.getAccess_token() == null) {
            throw new IllegalArgumentException("유효하지 않은 OAuth 토큰입니다.");
        }
        
        log.debug("카카오 프로필 요청 시작");
        
        HttpHeaders headers = new HttpHeaders();
        headers.add("Authorization", "Bearer " + oAuthToken.getAccess_token());

        HttpEntity<MultiValueMap<String, String>> kakaoProfileRequest = new HttpEntity<>(headers);

        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    "https://kapi.kakao.com/v2/user/me", 
                    HttpMethod.GET, 
                    kakaoProfileRequest, 
                    String.class
            );
            
            log.debug("카카오 프로필 응답 상태: {}", response.getStatusCode());
            
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new RuntimeException("카카오 프로필 요청 실패: " + response.getStatusCode() + " - " + response.getBody());
            }

            KakaoProfile kakaoProfile = objectMapper.readValue(response.getBody(), KakaoProfile.class);
            
            if (kakaoProfile.getId() == null) {
                throw new RuntimeException("카카오 사용자 ID가 비어있습니다.");
            }
            
            log.debug("카카오 프로필 조회 완료: id={}", kakaoProfile.getId());
            return kakaoProfile;
            
        } catch (RestClientException e) {
            log.error("카카오 프로필 요청 중 네트워크 오류: {}", e.getMessage());
            throw new RuntimeException("카카오 서버 연결 실패: " + e.getMessage());
        } catch (JacksonException e) {
            log.error("카카오 프로필 응답 파싱 오류: {}", e.getMessage());
            throw new RuntimeException("카카오 프로필 응답 파싱 실패: " + e.getMessage());
        } catch (Exception e) {
            log.error("카카오 프로필 요청 중 예상치 못한 오류: {}", e.getMessage());
            throw new RuntimeException("카카오 프로필 요청 실패: " + e.getMessage());
        }
    }
}
