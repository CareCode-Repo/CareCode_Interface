package com.carecode.domain.facility.app;

import com.carecode.domain.facility.entity.FacilityWaitlist;
import com.carecode.domain.facility.repository.FacilityWaitlistRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 다른 도메인이 입소 대기 데이터를 읽고 쓰는 입구. FacilityWaitlistRepository 는 facility 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class FacilityWaitlistStore {

    private final FacilityWaitlistRepository repository;

    public List<FacilityWaitlist> findByUserIdOrderByAppliedAtDesc(Long userId) {
        return repository.findByUserIdOrderByAppliedAtDesc(userId);
    }
}
