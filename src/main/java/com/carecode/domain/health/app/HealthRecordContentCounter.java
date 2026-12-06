package com.carecode.domain.health.app;

import com.carecode.domain.health.repository.HealthRecordRepository;
import com.carecode.domain.user.app.UserContentCounter;
import com.carecode.domain.user.app.UserContentKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class HealthRecordContentCounter implements UserContentCounter {

    private final HealthRecordRepository healthRecordRepository;

    @Override
    public UserContentKind kind() {
        return UserContentKind.HEALTH_RECORD;
    }

    @Override
    public long countByUser(Long userId) {
        return healthRecordRepository.countByUserId(userId);
    }
}
