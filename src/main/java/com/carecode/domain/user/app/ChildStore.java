package com.carecode.domain.user.app;

import com.carecode.domain.user.entity.Child;
import com.carecode.domain.user.repository.ChildRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 다른 도메인이 자녀 데이터를 읽고 쓰는 입구. ChildRepository 는 user 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class ChildStore {

    private final ChildRepository repository;

    public Optional<Child> findById(Long id) {
        return repository.findById(id);
    }

    public List<Child> findByUserIdOrderByCreatedAtDesc(Long userId) {
        return repository.findByUserIdOrderByCreatedAtDesc(userId);
    }
}
