package com.carecode.domain.community.app;

import com.carecode.domain.community.entity.Post;
import com.carecode.domain.community.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 다른 도메인이 게시글 데이터를 읽고 쓰는 입구. PostRepository 는 community 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class PostStore {

    private final PostRepository repository;

    public Optional<Post> findById(Long id) {
        return repository.findById(id);
    }

    public Page<Post> findAll(Pageable pageable) {
        return repository.findAll(pageable);
    }
}
