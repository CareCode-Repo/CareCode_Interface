package com.carecode.domain.policy.service;

import com.carecode.core.counter.ViewCountSink;
import com.carecode.domain.policy.repository.PolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** 정책 조회수 버퍼를 DB 에 더한다. */
@Component
@RequiredArgsConstructor
public class PolicyViewCountSink implements ViewCountSink {

    public static final String TYPE = "policy";

    private final PolicyRepository repository;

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
