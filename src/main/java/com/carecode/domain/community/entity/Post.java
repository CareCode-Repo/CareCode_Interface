package com.carecode.domain.community.entity;

import com.carecode.domain.user.entity.User;
import org.hibernate.annotations.DynamicUpdate;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 커뮤니티 게시글 엔티티 */
// 바뀐 컬럼만 UPDATE 한다. 전체 컬럼을 쓰면 조회수·좋아요 수처럼 원자적 UPDATE 로 올린 값을
// 처음 읽은 시점의 값으로 되돌린다(댓글 작성·리뷰 작성·동기화 upsert 경로).
@DynamicUpdate
@Entity
@Table(name = "TBL_POST")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Post {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "title", nullable = false)
    private String title;
    
    @Column(name = "content", columnDefinition = "TEXT")
    private String content;
    
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;
    
    @Column(name = "author_name")
    private String authorName;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false)
    private PostCategory category;
    
    @Column(name = "is_anonymous")
    private Boolean isAnonymous;
    
    @Column(name = "view_count")
    private Integer viewCount;
    
    @Column(name = "like_count")
    private Integer likeCount;
    
    @Column(name = "comment_count")
    private Integer commentCount;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private PostStatus status;
    
    @Column(name = "is_active")
    private Boolean isActive;
    
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    @OneToMany(mappedBy = "post", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<Comment> comments = new ArrayList<>();
    
    /**
     * 태그 목록.
     *
     * <p>목록 응답에 태그 이름이 들어가므로 한 페이지를 그리면 게시글 수만큼 태그 조회가 나갔다.
     * 페이징 쿼리에 컬렉션을 join fetch 하면 Hibernate 가 전체 행을 읽어 메모리에서 페이징하므로
     * (HHH000104) 그 방향 대신 배치 로딩을 쓴다. 한 페이지의 태그를 IN 절 한 번으로 가져온다.
     */
    @ManyToMany
    @JoinTable(
        name = "TBL_POST_TAGS",
        joinColumns = @JoinColumn(name = "POST_ID"),
        inverseJoinColumns = @JoinColumn(name = "TAG_ID")
    )
    @org.hibernate.annotations.BatchSize(size = 100)
    @Builder.Default
    private List<Tag> tags = new ArrayList<>();
    
    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
        if (viewCount == null) viewCount = 0;
        if (likeCount == null) likeCount = 0;
        if (commentCount == null) commentCount = 0;
        if (isActive == null) isActive = true;
        if (isAnonymous == null) isAnonymous = false;
        if (status == null) status = PostStatus.PUBLISHED;
    }
    
    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    // 게시글에 댓글 추가
    public void addComment(Comment comment) {
        comments.add(comment);
        comment.setPost(this);
        this.commentCount = comments.size();
    }

    // 게시글에서 댓글 제거
    public void removeComment(Comment comment) {
        comments.remove(comment);
        comment.setPost(null);
        this.commentCount = comments.size();
    }

    // 조회수 증가
    public void incrementViewCount() {
        this.viewCount++;
    }

    // 좋아요 수 증가
    public void incrementLikeCount() {
        this.likeCount++;
    }

    // 좋아요 수 감소
    public void decrementLikeCount() {
        if (this.likeCount > 0) {
            this.likeCount--;
        }
    }

    // 게시글 상태 변경
    public void updateStatus(PostStatus status) {
        this.status = status;
        if (status == PostStatus.DELETED) {
            this.isActive = false;
        }
    }

    // 태그 추가
    public void addTag(Tag tag) {
        if (!tags.contains(tag)) {
            tags.add(tag);
        }
    }

    // 태그 제거
    public void removeTag(Tag tag) {
        tags.remove(tag);
    }

    // 모든 태그 제거
    public void clearTags() {
        tags.clear();
    }
} 