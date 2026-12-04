package com.carecode.domain.facility.service;

import com.carecode.core.counter.ViewCountSink;
import com.carecode.domain.facility.repository.CareFacilityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** 시설 조회수 버퍼를 DB 에 더한다. */
@Component
@RequiredArgsConstructor
public class FacilityViewCountSink implements ViewCountSink {

    public static final String TYPE = "facility";

    private final CareFacilityRepository repository;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    @Transactional
    public void apply(Map<Long, Long> deltas) {
        deltas.forEach(repository::addViewCount);
    }
}
