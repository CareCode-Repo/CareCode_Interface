package com.carecode.batch;

import com.carecode.domain.facility.entity.CareFacilityBooking;
import com.carecode.domain.facility.repository.CareFacilityBookingRepository;
import com.carecode.domain.notification.entity.Notification;
import com.carecode.domain.notification.service.NotificationCreationService;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 시설 예약 전날 리마인더.
 *
 * <p>예전에는 읽기 전용 트랜잭션 안에서 알림을 저장했고(쓰기), 시설이 반려한 예약에도 안내를 보냈다.
 * 이제 대기·확정 예약만 안내하고, 한 건마다 트랜잭션을 따로 연다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.scheduler.batch.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class BookingReminderScheduler {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("M월 d일 HH:mm");

    /** 아직 방문할 예약만 안내한다. 취소·반려·완료는 대상이 아니다. */
    private static final Set<CareFacilityBooking.BookingStatus> REMINDABLE =
            EnumSet.of(CareFacilityBooking.BookingStatus.PENDING, CareFacilityBooking.BookingStatus.CONFIRMED);

    private final CareFacilityBookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final NotificationCreationService notificationCreationService;
    private final TransactionTemplate transactionTemplate;

    /** 매일 오후 6시에 다음날 예약을 안내한다. */
    @Scheduled(cron = "${app.scheduler.booking.cron:0 0 18 * * *}", zone = "Asia/Seoul")
    @SchedulerLock(name = "BookingReminderScheduler.sendBookingReminders", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void sendBookingReminders() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        List<Long> bookingIds = bookingRepository.findBookingsBetween(
                        tomorrow.atStartOfDay(), tomorrow.plusDays(1).atStartOfDay()).stream()
                .filter(booking -> REMINDABLE.contains(booking.getStatus()))
                .map(CareFacilityBooking::getId)
                .toList();

        int sent = 0;
        for (Long bookingId : bookingIds) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> remind(bookingId)))) {
                    sent++;
                }
            } catch (Exception e) {
                log.error("예약 리마인더 발송 실패 - bookingId={}", bookingId, e);
            }
        }
        log.info("예약 리마인더 발송 완료 - 대상={}, 성공={}", bookingIds.size(), sent);
    }

    private boolean remind(Long bookingId) {
        CareFacilityBooking booking = bookingRepository.findById(bookingId).orElse(null);
        if (booking == null || !REMINDABLE.contains(booking.getStatus())) {
            return false;
        }
        User user = userRepository.findByUserId(booking.getUserId()).orElse(null);
        if (user == null) {
            return false;
        }

        String facilityName = booking.getFacility() != null ? booking.getFacility().getName() : "시설";
        String message = String.format("내일 %s 예약이 있습니다. (%s, %s)",
                facilityName,
                booking.getStartTime().format(TIME_FORMAT),
                booking.getChildName() != null ? booking.getChildName() : "");

        notificationCreationService.createAndSend(
                user, Notification.NotificationType.SYSTEM, "예약 안내", message);
        return true;
    }
}
