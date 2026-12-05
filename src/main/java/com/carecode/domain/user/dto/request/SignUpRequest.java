package com.carecode.domain.user.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * 이메일 회원가입 요청 DTO.
 *
 * <p>가입자가 정할 수 있는 값만 둔다. {@code role}·{@code provider}·{@code isActive} 등 서버가 정할
 * 필드는 받을 자리가 없어 요청에 넣어도 버려진다(#82). 응답 DTO 를 요청 본문으로 재사용하지 말 것.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SignUpRequest {

    @NotBlank(message = "이메일은 필수입니다")
    @Email(message = "이메일 형식이 올바르지 않습니다")
    @Size(max = 255, message = "이메일이 너무 깁니다")
    private String email;

    /**
     * 상한을 두는 건 BCrypt 가 72바이트 이후를 무시하기 때문이다(그 뒤는 검사되지 않는다).
     * 영문 기준 64자면 안쪽이다. 한글은 글자당 3바이트라 24자를 넘으면 뒷부분이 잘린다.
     */
    @NotBlank(message = "비밀번호는 필수입니다")
    @Size(min = 8, max = 64, message = "비밀번호는 8~64자여야 합니다")
    private String password;

    @NotBlank(message = "이름은 필수입니다")
    @Size(max = 50, message = "이름은 50자를 넘을 수 없습니다")
    private String name;

    @Pattern(regexp = "^[0-9+\\-() ]{0,20}$", message = "전화번호 형식이 올바르지 않습니다")
    private String phoneNumber;

    @Past(message = "생년월일은 과거 날짜여야 합니다")
    private LocalDate birthDate;

    /** Gender.valueOf 에 그대로 넘기므로 enum 이름만 받는다. 다른 값이면 예전에는 500 이었다. */
    @Pattern(regexp = "^(MALE|FEMALE|OTHER)$", message = "성별은 MALE, FEMALE, OTHER 중 하나여야 합니다")
    private String gender;

    @Size(max = 255, message = "주소가 너무 깁니다")
    private String address;

    /** POST /auth/verify-code 가 돌려준 가입 토큰. 없으면 이메일 미인증으로 가입된다. */
    private String verificationToken;
}
