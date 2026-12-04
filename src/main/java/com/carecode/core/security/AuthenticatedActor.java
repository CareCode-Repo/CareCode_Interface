package com.carecode.core.security;

/**
 * 인증 객체의 details 에 싣는 호출자 식별자.
 *
 * <p>principal 은 이메일이라(사용자 조회 키) 로그·감사 기록에 그대로 쓰면 개인정보가 남는다.
 * 토큰의 공개 userId 를 따로 실어, 감사 기록이 DB 조회 없이 "누가" 를 남길 수 있게 한다.
 */
public record AuthenticatedActor(String userId) {
}
