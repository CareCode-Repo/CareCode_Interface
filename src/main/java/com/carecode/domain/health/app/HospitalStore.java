package com.carecode.domain.health.app;

import com.carecode.domain.health.entity.Hospital;
import com.carecode.domain.health.repository.HospitalRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 다른 도메인이 병원 데이터를 읽고 쓰는 입구. HospitalRepository 는 health 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class HospitalStore {

    private final HospitalRepository repository;

    public Optional<Hospital> findById(Long id) {
        return repository.findById(id);
    }

    public void delete(Hospital entity) {
        repository.delete(entity);
    }

    public Page<Hospital> findAll(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public long count() {
        return repository.count();
    }

    public List<Hospital> findTop2ByOrderByCreatedAtDesc() {
        return repository.findTop2ByOrderByCreatedAtDesc();
    }
}
