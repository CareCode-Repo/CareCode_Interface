package com.carecode.domain.facility.app;

import com.carecode.domain.facility.entity.CareFacility;
import com.carecode.domain.facility.repository.CareFacilityRepository;
import com.carecode.domain.facility.entity.FacilityType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 다른 도메인이 돌봄 시설 데이터를 읽고 쓰는 입구. CareFacilityRepository 는 facility 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class CareFacilityStore {

    private final CareFacilityRepository repository;

    public List<CareFacility> findByChildAge(Integer childAge) {
        return repository.findByChildAge(childAge);
    }

    public List<CareFacility> findPopularFacilities(Pageable pageable) {
        return repository.findPopularFacilities(pageable);
    }

    public Page<CareFacility> findBySearchCriteria(String keyword, FacilityType facilityType,
                                                   String address, Pageable pageable) {
        return repository.findBySearchCriteria(keyword, facilityType, address, pageable);
    }
}
