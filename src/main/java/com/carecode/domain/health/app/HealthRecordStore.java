package com.carecode.domain.health.app;

import com.carecode.domain.health.entity.HealthRecord;
import com.carecode.domain.health.repository.HealthRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 다른 도메인이 건강 기록 데이터를 읽고 쓰는 입구. HealthRecordRepository 는 health 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class HealthRecordStore {

    private final HealthRecordRepository repository;

    public Optional<HealthRecord> findById(Long id) {
        return repository.findById(id);
    }

    public void delete(HealthRecord entity) {
        repository.delete(entity);
    }

    public Page<HealthRecord> findAll(Pageable pageable) {
        return repository.findAll(pageable);
    }
}
