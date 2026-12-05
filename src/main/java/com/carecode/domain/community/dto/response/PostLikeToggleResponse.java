package com.carecode.domain.community.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 좋아요 토글 결과. 화면이 자체 +1 하면 다른 기기와 어긋나므로 상태와 총 개수를 함께 준다.
 *
 * <p>{@code @JsonProperty} 는 Lombok 클래스로 바꿔도 Jackson 이 키를 {@code liked} 로 바꾸지 않게 고정한다.
 * 프런트는 {@code isLiked} 를 필수로 읽는다.
 */
public record PostLikeToggleResponse(
        @JsonProperty("isLiked") boolean isLiked,
        long likeCount) {
}
