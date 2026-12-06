package com.carecode.domain.user.service;

import com.carecode.core.security.audit.SecurityAuditLogger;
import com.carecode.domain.user.app.CurrentUserFacade;
import com.carecode.domain.user.app.UserContentCounter;
import com.carecode.domain.user.app.UserContentKind;
import com.carecode.domain.user.dto.request.ConsentUpdateRequest;
import com.carecode.domain.user.dto.response.ConsentStatusResponse;
import com.carecode.domain.user.dto.response.MyDataExportResponse;
import com.carecode.domain.user.entity.ConsentType;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.entity.UserConsent;
import com.carecode.domain.user.repository.ChildRepository;
import com.carecode.domain.user.repository.UserConsentRepository;
import com.carecode.domain.user.repository.UserRepository;
import com.carecode.domain.user.service.refreshtoken.RefreshTokenStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 개인정보 관련 기능: 동의 이력 관리, 내 데이터 열람, 파기. 개인정보보호법상 정보주체는 자신의 정보를 열람하고 처리 정지·삭제를 요구할 수 있다. */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PrivacyService {

    private final UserConsentRepository consentRepository;
    private final UserRepository userRepository;
    private final ChildRepository childRepository;
    private final List<UserContentCounter> contentCounters;
    private final CurrentUserFacade currentUserFacade;
    private final RefreshTokenStore refreshTokenStore;
    private final SecurityAuditLogger auditLogger;

    /** 동의 상태를 기록한다. 기존 행을 수정하지 않고 새 이력을 남긴다. 언제 무엇에 동의/철회했는지 추적해야 하기 때문이다. */
    @Transactional
    public ConsentStatusResponse recordConsent(ConsentUpdateRequest request, String ipAddress) {
        User user = currentUserFacade.requireCurrentUser();

        if (request.getConsentType().isRequired() && !request.isGranted()) {
            log.info("필수 항목 철회 요청 - userId={}, type={}", user.getId(), request.getConsentType());
        }

        UserConsent consent = UserConsent.builder()
                .user(user)
                .consentType(request.getConsentType())
                .policyVersion(request.getPolicyVersion())
                .granted(request.isGranted())
                .ipAddress(ipAddress)
                .build();

        consentRepository.save(consent);
        return getConsentStatus();
    }

    /** 항목별 현재 동의 상태. */
    public ConsentStatusResponse getConsentStatus() {
        User user = currentUserFacade.requireCurrentUser();

        // 항목마다 조회하지 않고 이력을 한 번 읽어 항목별 최신 기록을 고른다(최신순이라 처음 본 것이 최신).
        Map<ConsentType, UserConsent> latestByType = new java.util.EnumMap<>(ConsentType.class);
        for (UserConsent consent : consentRepository.findHistory(user.getId())) {
            latestByType.putIfAbsent(consent.getConsentType(), consent);
        }

        List<ConsentStatusResponse.ConsentItem> items = new ArrayList<>();
        for (ConsentType type : ConsentType.values()) {
            UserConsent latest = latestByType.get(type);
            items.add(ConsentStatusResponse.ConsentItem.builder()
                    .consentType(type.name())
                    .displayName(type.getDisplayName())
                    .required(type.isRequired())
                    .granted(latest != null && latest.isGranted())
                    .policyVersion(latest != null ? latest.getPolicyVersion() : null)
                    .updatedAt(latest != null ? latest.getCreatedAt() : null)
                    .build());
        }

        return ConsentStatusResponse.builder().consents(items).build();
    }

    public List<ConsentStatusResponse.ConsentHistoryItem> getConsentHistory() {
        User user = currentUserFacade.requireCurrentUser();
        return consentRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(c -> ConsentStatusResponse.ConsentHistoryItem.builder()
                        .consentType(c.getConsentType().name())
                        .displayName(c.getConsentType().getDisplayName())
                        .granted(c.isGranted())
                        .policyVersion(c.getPolicyVersion())
                        .createdAt(c.getCreatedAt())
                        .build())
                .toList();
    }

    /** 내 데이터 전체 내려받기. 정보주체의 열람권 행사에 대응한다. 비밀번호 등 인증 정보는 포함하지 않는다. */
    public MyDataExportResponse exportMyData() {
        User user = currentUserFacade.requireCurrentUser();

        return new MyDataExportResponse(
                LocalDateTime.now(),
                MyDataExportResponse.Profile.from(user),
                childRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                        .map(MyDataExportResponse.ChildData::from)
                        .toList(),
                (int) countContent(UserContentKind.HEALTH_RECORD, user.getId()),
                countContent(UserContentKind.POST, user.getId()),
                getConsentHistory());
    }

    /** 해당 종류를 세는 도메인이 등록돼 있지 않으면 0 이다. */
    private long countContent(UserContentKind kind, Long userId) {
        return contentCounters.stream()
                .filter(counter -> counter.kind() == kind)
                .mapToLong(counter -> counter.countByUser(userId))
                .sum();
    }

    /** 회원 탈퇴(파기 요청). 행을 지우지 않고 개인정보만 익명화한다: 게시글·댓글을 함께 지우면 다른 이용자의 대화 맥락이 깨진다. */
    @Transactional
    public void deleteMyAccount() {
        User user = currentUserFacade.requireCurrentUser();

        // 무엇을 지우는지는 User 엔티티가 안다. 관리자 탈퇴 처리도 같은 메서드를 쓴다.
        String userId = user.getUserId();
        user.withdraw();
        userRepository.save(user);
        // 탈퇴한 계정의 다른 기기 세션도 함께 끊는다.
        refreshTokenStore.removeAllForUser(userId);
        auditLogger.record(SecurityAuditLogger.Event.ACCOUNT_DELETED_BY_USER, Map.of("target", user.getId()));
        log.info("회원 탈퇴 처리 완료 - userId={}", user.getId());
    }
}
