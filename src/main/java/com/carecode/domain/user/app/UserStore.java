package com.carecode.domain.user.app;

import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 다른 도메인이 사용자 데이터를 읽고 쓰는 입구. UserRepository 는 user 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class UserStore {

    private final UserRepository repository;

    public Optional<User> findById(Long id) {
        return repository.findById(id);
    }

    public User save(User entity) {
        return repository.save(entity);
    }

    public Page<User> findAll(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public long count() {
        return repository.count();
    }

    public User getReferenceById(Long id) {
        return repository.getReferenceById(id);
    }

    public Optional<User> findByUserId(String userId) {
        return repository.findByUserId(userId);
    }

    public Optional<User> findByEmail(String email) {
        return repository.findByEmail(email);
    }

    /** 탈퇴(소프트 삭제)하지 않은 사용자만. */
    public Optional<User> findByEmailAndDeletedAtIsNull(String email) {
        return repository.findByEmailAndDeletedAtIsNull(email);
    }

    public List<User> findByIsActiveTrue() {
        return repository.findByIsActiveTrue();
    }

    public List<Object[]> countUsersGroupedByMonthSince(LocalDateTime since) {
        return repository.countUsersGroupedByMonthSince(since);
    }

    /** 최근 가입한 사용자 두 명. 탈퇴한 사용자는 뺀다. */
    public List<User> findTop2ByDeletedAtIsNullOrderByCreatedAtDesc() {
        return repository.findTop2ByDeletedAtIsNullOrderByCreatedAtDesc();
    }
}
