package com.carecode.batch;

import com.carecode.domain.health.entity.VaccinationSchedule;
import com.carecode.domain.health.entity.VaccineType;
import com.carecode.domain.health.repository.VaccinationScheduleRepository;
import com.carecode.domain.notification.entity.Notification;
import com.carecode.domain.notification.service.NotificationCreationService;
import com.carecode.domain.user.entity.Child;
import com.carecode.domain.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("VaccinationReminderScheduler - 건별 트랜잭션")
class VaccinationReminderSchedulerTest {

    @Mock private VaccinationScheduleRepository scheduleRepository;
    @Mock private NotificationCreationService notificationCreationService;
    @Mock private TransactionTemplate transactionTemplate;

    @InjectMocks private VaccinationReminderScheduler scheduler;

    private VaccinationSchedule schedule(long id, User parent) {
        Child child = mock(Child.class);
        when(child.getUser()).thenReturn(parent);
        when(child.getName()).thenReturn("아이" + id);
        VaccinationSchedule schedule = mock(VaccinationSchedule.class);
        when(schedule.getId()).thenReturn(id);
        when(schedule.getChild()).thenReturn(child);
        when(schedule.getDueDate()).thenReturn(LocalDate.now().plusDays(3));
        when(schedule.getDoseNumber()).thenReturn(1);
        when(schedule.getVaccineType()).thenReturn(VaccineType.values()[0]);
        when(scheduleRepository.findById(id)).thenReturn(Optional.of(schedule));
        return schedule;
    }

    @Test
    @DisplayName("한 건이 실패해도 나머지는 발송되고 발송 표시가 남는다")
    void oneFailureDoesNotUndoOthers() {
        ReflectionTestUtils.setField(scheduler, "reminderDaysBefore", 7);
        when(transactionTemplate.execute(any())).thenAnswer(inv ->
                inv.<TransactionCallback<?>>getArgument(0).doInTransaction(null));

        User failing = User.builder().id(1L).build();
        User ok = User.builder().id(2L).build();
        VaccinationSchedule first = schedule(1L, failing);
        VaccinationSchedule second = schedule(2L, ok);
        when(scheduleRepository.findPendingReminders(any(), any())).thenReturn(List.of(first, second));
        when(notificationCreationService.createAndSend(eq(failing), any(Notification.NotificationType.class), anyString(), anyString()))
                .thenThrow(new IllegalStateException("메일 서버 오류"));

        scheduler.sendVaccinationReminders();

        verify(transactionTemplate, times(2)).execute(any());
        verify(second).markReminderSent();
        verify(first, times(0)).markReminderSent();
    }
}
