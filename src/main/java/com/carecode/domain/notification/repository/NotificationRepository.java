package com.carecode.domain.notification.repository;

import com.carecode.domain.notification.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/** 알림 리포지토리 인터페이스 */
@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    // 사용자별 알림 목록 조회
    Page<Notification> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    // 사용자별 알림 목록 조회 (전체)
    List<Notification> findByUserIdOrderByCreatedAtDesc(Long userId);

    // 읽지 않은 알림 조회
    List<Notification> findByUserIdAndIsReadFalse(Long userId);

    // 알림 타입별 조회
    List<Notification> findByUserIdAndNotificationTypeOrderByCreatedAtDesc(Long userId, Notification.NotificationType notificationType);

    // 기간별 알림 조회
    @Query("SELECT n FROM Notification n WHERE n.user.id = :userId AND n.createdAt BETWEEN :startDate AND :endDate")
    List<Notification> findByDateRange(@Param("userId") Long userId, 
                                      @Param("startDate") LocalDateTime startDate, 
                                      @Param("endDate") LocalDateTime endDate);

    // 사용자별 알림 개수 조회
    long countByUserId(Long userId);

    // 알림 타입별 개수 조회
    /** 사용자 알림을 종류별로 센다. 종류마다 COUNT 를 한 번씩 부르던 것을 한 번으로 줄였다. */
    @Query("SELECT n.notificationType, COUNT(n) FROM Notification n WHERE n.user.id = :userId GROUP BY n.notificationType")
    List<Object[]> countByTypeForUser(@Param("userId") Long userId);

    // 읽음/읽지 않음별 알림 개수 조회
    long countByUserIdAndIsRead(Long userId, boolean isRead);

    // 모든 알림을 읽음으로 처리
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.isRead = false")
    void markAllAsRead();

    // 특정 알림들을 읽음으로 처리
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.id IN :notificationIds")
    void markAsReadByIds(@Param("notificationIds") List<Long> notificationIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.isRead = false AND n.user.id = :userId")
    void markAllAsReadForUser(@Param("userId") Long userId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.id IN :notificationIds AND n.user.id = :userId")
    void markAsReadByIdsForUser(@Param("notificationIds") List<Long> notificationIds, @Param("userId") Long userId);
} 