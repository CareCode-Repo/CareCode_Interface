package com.carecode.domain.user.service;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private static final String CODE_KEY_PREFIX = "email:verify:";
    private static final String ATTEMPT_KEY_PREFIX = "email:verify:attempt:";
    private static final String COOLDOWN_KEY_PREFIX = "email:verify:cooldown:";
    private static final String VERIFIED_KEY_PREFIX = "email:verified:";

    /** 코드를 맞힌 뒤 가입을 마칠 때까지 "인증된 주소" 로 기억하는 시간. */
    private static final Duration VERIFIED_TTL = Duration.ofMinutes(30);

    /** 코드 유효 시간. 짧을수록 안전하지만 사용자가 메일함을 여는 시간은 줘야 한다. */
    private static final Duration CODE_TTL = Duration.ofMinutes(5);

    /** 한 코드에 허용하는 검증 시도 횟수. 6자리 코드를 무제한으로 맞춰볼 수 없게 한다. */
    private static final int MAX_VERIFY_ATTEMPTS = 5;

    /** 재발송 최소 간격. 같은 주소로 메일을 연타 발송하지 못하게 한다. */
    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);

    /**
     * 인증번호는 보안 값이다. Math.random() 은 선형 합동 생성기라 이전 출력에서 다음 값을
     * 예측할 수 있어 인증 수단으로 쓰면 안 된다.
     */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final JavaMailSender mailSender;
    private final RedisTemplate<String, String> redisTemplate;

    @Value("${spring.mail.username}")
    private String fromEmail;

    public void sendVerificationCode(String email) {
        email = normalize(email);
        // 재발송 쿨다운. 메일 발송은 비용이 들고, 수신자 입장에서는 그대로 스팸이 된다.
        String cooldownKey = COOLDOWN_KEY_PREFIX + email;
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(cooldownKey, "1", RESEND_COOLDOWN);
        if (Boolean.FALSE.equals(acquired)) {
            throw new IllegalArgumentException("인증번호는 1분에 한 번만 요청할 수 있습니다.");
        }

        String code = generateCode();
        redisTemplate.opsForValue().set(CODE_KEY_PREFIX + email, code, CODE_TTL.toMinutes(), TimeUnit.MINUTES);
        // 새 코드를 냈으니 이전 코드에 쌓인 시도 횟수는 의미가 없다.
        redisTemplate.delete(ATTEMPT_KEY_PREFIX + email);

        String subject = "[CareCode] 이메일 인증번호 안내";
        String htmlContent =
            "<html><body style='font-family: Arial, sans-serif; background: #f9f9f9; padding: 24px;'>" +
            "<div style='max-width: 480px; margin: auto; background: #fff; border-radius: 8px; box-shadow: 0 2px 8px #eee; padding: 32px;'>" +
            "<h2 style='color: #4a90e2;'>CareCode 이메일 인증</h2>" +
            "<p>안녕하세요!<br>CareCode 서비스 이용을 위한 <b>이메일 인증번호</b>를 안내드립니다.</p>" +
            "<div style='margin: 24px 0; text-align: center;'>" +
            "<span style='display: inline-block; font-size: 2rem; letter-spacing: 8px; color: #222; background: #f3f6fa; padding: 12px 32px; border-radius: 6px; border: 1px solid #e0e0e0;'>" + code + "</span>" +
            "</div>" +
            "<ul style='color: #888; font-size: 0.95rem;'>" +
            "<li>인증번호는 <b>5분간</b>만 유효합니다.</li>" +
            "<li>타인에게 인증번호를 절대 알려주지 마세요.</li>" +
            "</ul>" +
            "<p style='margin-top: 32px; color: #aaa; font-size: 0.9rem;'>감사합니다.<br>CareCode 팀 드림</p>" +
            "</div></body></html>";
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, false, "UTF-8");
            helper.setTo(email);
            helper.setFrom(fromEmail);
            helper.setSubject(subject);
            helper.setText(htmlContent, true); // true = HTML
            mailSender.send(mimeMessage);
        } catch (Exception e) {
            // 발송이 실패했는데 쿨다운만 남으면 사용자가 1분간 재시도조차 못 한다.
            redisTemplate.delete(cooldownKey);
            throw new RuntimeException("이메일 발송 중 오류가 발생했습니다.", e);
        }
    }

    /**
     * 인증번호 검증.
     *
     * <p>코드가 6자리 숫자라 후보가 90만 개뿐이다. 시도 횟수를 세지 않으면 유효 시간 5분 안에
     * 전수 조회가 가능하므로, 코드당 {@value #MAX_VERIFY_ATTEMPTS} 회를 넘기면 코드를 폐기한다.
     */
    public boolean verifyCode(String email, String code) {
        email = normalize(email);
        String codeKey = CODE_KEY_PREFIX + email;
        String attemptKey = ATTEMPT_KEY_PREFIX + email;

        String savedCode = redisTemplate.opsForValue().get(codeKey);
        if (savedCode == null) {
            return false;
        }

        Long attempts = redisTemplate.opsForValue().increment(attemptKey);
        if (attempts != null && attempts == 1L) {
            // 코드와 수명을 맞춰 둬야 카운터만 남아 다음 코드까지 막는 일이 없다.
            redisTemplate.expire(attemptKey, CODE_TTL);
        }
        if (attempts != null && attempts > MAX_VERIFY_ATTEMPTS) {
            log.warn("이메일 인증번호 시도 횟수 초과 - 코드를 폐기합니다.");
            redisTemplate.delete(codeKey);
            redisTemplate.delete(attemptKey);
            return false;
        }

        // 코드 길이가 노출되지 않도록 상수 시간 비교를 쓴다.
        boolean matched = MessageDigest.isEqual(
                savedCode.getBytes(StandardCharsets.UTF_8),
                code == null ? new byte[0] : code.getBytes(StandardCharsets.UTF_8));

        if (matched) {
            redisTemplate.delete(codeKey);
            redisTemplate.delete(attemptKey);
            return true;
        }
        return false;
    }

    /**
     * 코드를 맞힌 사람에게 가입용 일회성 토큰을 준다. 가입 요청은 이 토큰을 함께 보내야 인증된 주소로 저장된다.
     *
     * <p>표시를 이메일로만 기억하면, 주인이 코드를 맞힌 뒤 가입을 마치기 전에 다른 사람이 같은 주소로
     * 먼저 가입해 "인증됨" 을 가져갈 수 있다. 토큰은 코드를 맞힌 클라이언트만 갖는다.
     *
     * <p>기존 계정을 여기서 인증 처리하지 않는다. 이 경로는 비로그인 공개 API 라, 남의 주소로 먼저 가입해 둔
     * 계정을 주소 주인이 대신 인증해 주게 된다(로그인한 본인의 인증은 AuthController 가 따로 기록한다).
     */
    public String issueSignupToken(String email) {
        String token = UUID.randomUUID().toString();
        redisTemplate.opsForValue().set(VERIFIED_KEY_PREFIX + token, normalize(email), VERIFIED_TTL);
        return token;
    }

    /** 가입 토큰이 이 주소로 발급된 것인지. 토큰이 없으면 미인증. */
    public boolean isVerifiedForSignup(String email, String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        return normalize(email).equals(redisTemplate.opsForValue().get(VERIFIED_KEY_PREFIX + token));
    }

    /** 가입이 저장된 뒤 토큰을 지운다. 저장이 실패하면 토큰이 남아 다시 가입할 수 있다. */
    public void consumeSignupToken(String token) {
        if (token != null && !token.isBlank()) {
            redisTemplate.delete(VERIFIED_KEY_PREFIX + token);
        }
    }

    /** 주소 대소문자·앞뒤 공백이 달라도 같은 키를 쓴다 (DB 조회는 대소문자를 가리지 않는다). */
    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /** 000000~999999 를 균등하게 뽑는다. 앞자리가 0 이어도 6자리를 유지한다. */
    private String generateCode() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }
}
