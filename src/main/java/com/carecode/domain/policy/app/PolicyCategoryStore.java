package com.carecode.domain.policy.app;

import com.carecode.domain.policy.entity.PolicyCategory;
import com.carecode.domain.policy.repository.PolicyCategoryRepository;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 다른 도메인이 정책 카테고리 데이터를 읽고 쓰는 입구. PolicyCategoryRepository 는 policy 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class PolicyCategoryStore {

    private final PolicyCategoryRepository repository;

    public Optional<PolicyCategory> findById(Long id) {
        return repository.findById(id);
    }
}
