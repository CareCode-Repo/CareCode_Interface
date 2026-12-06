package com.carecode.domain.community.app;

import com.carecode.domain.community.repository.PostRepository;
import com.carecode.domain.user.app.UserContentCounter;
import com.carecode.domain.user.app.UserContentKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PostContentCounter implements UserContentCounter {

    private final PostRepository postRepository;

    @Override
    public UserContentKind kind() {
        return UserContentKind.POST;
    }

    @Override
    public long countByUser(Long userId) {
        return postRepository.countByAuthorId(userId);
    }
}
