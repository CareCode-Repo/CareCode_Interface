package com.carecode.domain.health.app;

import com.carecode.domain.health.service.VaccinationScheduleService;
import com.carecode.domain.user.app.ChildRegisteredEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 자녀가 등록되면 생년월일 기준 표준 예방접종 일정을 만든다. 등록과 같은 트랜잭션이라 실패하면 등록도 함께 롤백된다. */
@Component
@RequiredArgsConstructor
class ChildRegistrationListener {

    private final VaccinationScheduleService vaccinationScheduleService;

    @EventListener
    public void onChildRegistered(ChildRegisteredEvent event) {
        vaccinationScheduleService.generateScheduleForChild(event.childId());
    }
}
