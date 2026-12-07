package com.carecode.batch;

import com.carecode.domain.health.entity.VaccinationSchedule;
import com.carecode.domain.health.repository.VaccinationScheduleRepository;
import com.carecode.domain.notification.entity.Notification;
import com.carecode.domain.notification.service.NotificationCreationService;
import com.carecode.domain.user.entity.Child;
import com.carecode.domain.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;

/**
 * 예방접종 사전 알림. 접종 예정일 D-reminderDaysBefore 구간에 들어온 일정을 찾아 보호자에게 알린다.
 *
 * <p>한 건마다 트랜잭션을 따로 연다. 예전에는 배치 전체가 트랜잭션 하나라, 중간에 한 건이
 * 실패하면 catch 로 삼켜도 트랜잭션이 rollback-only 가 되어 커밋에서 전부 되돌아갔다.
 * 이미 나간 알림의 "발송함" 표시까지 사라져 다음 날 같은 사람들에게 다시 발송됐다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.scheduler.batch.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class VaccinationReminderScheduler {

    private final VaccinationScheduleRepository scheduleRepository;
    private final NotificationCreationService notificationCreationService;
    private final TransactionTemplate transactionTemplate;

    @Value("${app.scheduler.vaccination.reminder-days-before:7}")
    private int reminderDaysBefore;

    /** 매일 오전 9시. */
    @Scheduled(cron = "${app.scheduler.vaccination.cron:0 0 9 * * *}", zone = "Asia/Seoul")
    @SchedulerLock(name = "VaccinationReminderScheduler.sendVaccinationReminders", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void sendVaccinationReminders() {
        LocalDate today = LocalDate.now();
        List<Long> targetIds = scheduleRepository.findPendingReminders(today, today.plusDays(reminderDaysBefore))
                .stream().map(VaccinationSchedule::getId).toList();
        if (targetIds.isEmpty()) {
            log.debug("예방접종 알림 대상 없음");
            return;
        }

        int sent = 0;
        for (Long scheduleId : targetIds) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> remind(scheduleId, today)))) {
                    sent++;
                }
            } catch (Exception e) {
                // 한 건 실패는 그 건만 되돌린다. 나머지 발송과 발송 표시는 그대로 남는다.
                log.error("예방접종 알림 발송 실패 - scheduleId={}", scheduleId, e);
            }
        }
        log.info("예방접종 알림 발송 완료 - 대상={}, 성공={}", targetIds.size(), sent);
    }

    private boolean remind(Long scheduleId, LocalDate today) {
        VaccinationSchedule schedule = scheduleRepository.findById(scheduleId).orElse(null);
        Child child = schedule != null ? schedule.getChild() : null;
        User parent = child != null ? child.getUser() : null;
        if (parent == null) {
            return false;
        }

        long daysLeft = today.until(schedule.getDueDate()).getDays();
        String message = String.format(
                "%s의 %s %d차 접종 예정일이 %s 남았습니다. (예정일: %s)",
                child.getName(),
                schedule.getVaccineType().getDisplayName(),
                schedule.getDoseNumber(),
                daysLeft <= 0 ? "오늘까지" : daysLeft + "일",
                schedule.getDueDate());

        notificationCreationService.createAndSend(
                parent, Notification.NotificationType.HEALTH, "예방접종 일정 안내", message);
        schedule.markReminderSent();
        return true;
    }
}
