package com.carecode.domain.user.entity;

import com.carecode.domain.facility.entity.Review;
import com.carecode.domain.community.entity.Post;
import com.carecode.domain.health.entity.HealthRecord;
import com.carecode.domain.notification.entity.Notification;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 사용자 엔티티 */
@Entity
@Table(name = "TBL_USER")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ID")
    private Long id; // PK
    
    @Column(name = "USER_ID", nullable = false)
    private String userId; // UK - 자동 생성
    
    @Column(name = "EMAIL", nullable = false, unique = true)
    private String email; // UK
    
    @Column(name = "PASSWORD")
    private String password; // OAuth 사용자는 null 가능
    
    @Column(name = "NAME", nullable = false)
    private String name;
    
    @Column(name = "PHONE_NUMBER")
    private String phoneNumber;
    
    @Column(name = "BIRTH_DATE")
    private LocalDate birthDate;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "GENDER")
    private Gender gender;
    
    @Column(name = "ADDRESS")
    private String address;
    
    @Column(name = "LATITUDE")
    private Double latitude;
    
    @Column(name = "LONGITUDE")
    private Double longitude;

    /** 가구 소득 / 기준중위소득 (%). 실제 금액은 받지 않는다. null 이면 미입력. */
    @Column(name = "INCOME_PERCENT")
    private Integer incomePercent;

    @Column(name = "HOUSEHOLD_SIZE")
    private Integer householdSize;
    
    @Column(name = "PROFILE_IMAGE_URL")
    private String profileImageUrl;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "ROLE", nullable = false)
    private UserRole role; // PARENT, CAREGIVER, ADMIN 등
    
    @Column(name = "PROVIDER")
    private String provider; // kakao, google, naver 등
    
    @Column(name = "PROVIDER_ID")
    private String providerId; // OAuth2 제공자의 사용자 ID
    
    @Column(name = "IS_ACTIVE", nullable = false)
    private Boolean isActive;
    
    @Column(name = "EMAIL_VERIFIED", nullable = false)
    private Boolean emailVerified;
    
    @Column(name = "REGISTRATION_COMPLETED", nullable = false)
    private Boolean registrationCompleted; // 카카오 사용자 가입 프로세스 완료 여부
    
    @Column(name = "DELETED_AT")
    private LocalDateTime deletedAt; // 소프트 삭제를 위한 삭제 시간
    
    @Column(name = "LAST_LOGIN_AT")
    private LocalDateTime lastLoginAt;
    
    @Column(name = "CREATED_AT", nullable = false)
    private LocalDateTime createdAt;
    
    @Column(name = "UPDATED_AT")
    private LocalDateTime updatedAt;
    
    // JPA 관계 매핑
    @OneToMany(mappedBy = "author", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Post> posts = new ArrayList<>();
    
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<HealthRecord> healthRecords = new ArrayList<>();
    
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Review> reviews = new ArrayList<>();
    
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Notification> notifications = new ArrayList<>();
    
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<Child> children = new ArrayList<>();
    
    @OneToOne(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private NotificationSettings notificationSettings;
    
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (isActive == null) isActive = true;
        if (emailVerified == null) emailVerified = false;
        if (registrationCompleted == null) registrationCompleted = false; // 카카오 사용자는 기본적으로 가입 미완료
        if (userId == null) {
            userId = "user_" + System.currentTimeMillis() + "_" + (int)(Math.random() * 1000);
        }
    }
    
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    /**
     * 탈퇴 처리. 개인 식별 정보를 지우고 계정을 비활성화한다.
     *
     * <p>게시글·댓글·건강기록 등 참조 데이터를 지키려고 물리 삭제 없이 <b>식별 정보만</b> 파기한다.
     * 본인·관리자 탈퇴 모두 이 메서드를 써야 한다. {@code userId} 는 게시글·알림이 작성자 참조에 쓰므로 남긴다.
     */
    public void withdraw() {
        String anonymized = "deleted_" + id;
        this.name = "탈퇴한 사용자";
        this.email = anonymized + "@deleted.local";
        this.password = null;
        this.phoneNumber = null;
        this.address = null;
        this.profileImageUrl = null;
        this.providerId = null;
        this.latitude = null;
        this.longitude = null;
        this.isActive = false;
        this.deletedAt = LocalDateTime.now();
    }
} 