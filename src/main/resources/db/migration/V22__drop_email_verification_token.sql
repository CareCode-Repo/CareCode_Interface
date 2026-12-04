-- 링크 방식 이메일 인증(GET /auth/verify)을 제거한다.
-- 토큰을 발급하는 코드(sendVerificationEmail)를 부르는 곳이 없어 이 테이블에는 행이 생긴 적이 없다.
-- 인증은 인증번호(Redis) 방식 하나로 통일했다.
DROP TABLE IF EXISTS TBL_EMAIL_VERIFICATION_TOKEN;
