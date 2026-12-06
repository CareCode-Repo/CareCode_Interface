package com.carecode.domain.notification.app;

import com.carecode.domain.notification.entity.Notification;
import com.carecode.domain.notification.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 다른 도메인이 알림 데이터를 읽고 쓰는 입구. NotificationRepository 는 notification 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class NotificationStore {

    private final NotificationRepository repository;

    public Optional<Notification> findById(Long id) {
        return repository.findById(id);
    }

    public Notification save(Notification entity) {
        return repository.save(entity);
    }

    public void delete(Notification entity) {
        repository.delete(entity);
    }

    public Page<Notification> findAll(Pageable pageable) {
        return repository.findAll(pageable);
    }
}
