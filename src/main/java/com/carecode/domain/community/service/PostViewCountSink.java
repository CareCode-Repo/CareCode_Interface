package com.carecode.domain.community.service;

import com.carecode.core.counter.ViewCountSink;
import com.carecode.domain.community.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** 게시글 조회수 버퍼를 DB 에 더한다. */
@Component
@RequiredArgsConstructor
public class PostViewCountSink implements ViewCountSink {

    public static final String TYPE = "post";

    private final PostRepository repository;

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
