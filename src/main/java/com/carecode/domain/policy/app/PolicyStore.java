package com.carecode.domain.policy.app;

import com.carecode.domain.policy.entity.Policy;
import com.carecode.domain.policy.repository.PolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 다른 도메인이 정책 데이터를 읽고 쓰는 입구. PolicyRepository 는 policy 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class PolicyStore {

    private final PolicyRepository repository;

    public Optional<Policy> findById(Long id) {
        return repository.findById(id);
    }

    public Policy save(Policy entity) {
        return repository.save(entity);
    }

    public void delete(Policy entity) {
        repository.delete(entity);
    }

    public Page<Policy> findAll(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public long count() {
        return repository.count();
    }

    public Optional<Policy> findByPolicyCode(String policyCode) {
        return repository.findByPolicyCode(policyCode);
    }

    public List<Policy> findByIsActiveTrue() {
        return repository.findByIsActiveTrue();
    }

    public List<Policy> findByChildAge(Integer childAge) {
        return repository.findByChildAge(childAge);
    }

    public List<Policy> findDeadlinesForChildAge(LocalDate from, LocalDate to, Integer childAge) {
        return repository.findDeadlinesForChildAge(from, to, childAge);
    }

    public List<Policy> findPopularPolicies(Pageable pageable) {
        return repository.findPopularPolicies(pageable);
    }

    public List<Policy> findTop1ByOrderByCreatedAtDesc() {
        return repository.findTop1ByOrderByCreatedAtDesc();
    }

    public Page<Policy> findBySearchCriteria(String keyword, String category, String location,
                                             Integer minAge, Integer maxAge, Pageable pageable) {
        return repository.findBySearchCriteria(keyword, category, location, minAge, maxAge, pageable);
    }
}
