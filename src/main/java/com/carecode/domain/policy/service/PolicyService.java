package com.carecode.domain.policy.service;

import com.carecode.core.config.CacheNames;
import com.carecode.core.counter.ViewCountBuffer;
import org.springframework.cache.annotation.Cacheable;
import com.carecode.core.annotation.LogExecutionTime;
import com.carecode.core.exception.PolicyNotFoundException;
import com.carecode.core.util.SortUtil;
import com.carecode.domain.policy.dto.request.PolicySearchRequest;
import com.carecode.domain.policy.entity.Policy;
import com.carecode.domain.policy.repository.PolicyRepository;
import com.carecode.domain.policy.mapper.PolicyMapper;
import com.carecode.domain.policy.dto.response.PolicyListResponse;
import com.carecode.domain.policy.dto.response.PolicyStatsSimpleResponse;
import com.carecode.domain.policy.dto.response.PolicyCategoryStatsResponse;
import com.carecode.domain.policy.dto.response.PolicyDto;
import com.carecode.domain.policy.dto.response.PolicyBookmarkResponse;
import com.carecode.domain.policy.entity.PolicyBookmark;
import com.carecode.domain.policy.repository.PolicyBookmarkRepository;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/** 정책 서비스 클래스 육아 지원 정책 관련 비즈니스 로직 처리 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class PolicyService {

    private final PolicyRepository policyRepository;
    private final ViewCountBuffer viewCountBuffer;
    private final PolicyBookmarkRepository policyBookmarkRepository;
    private final UserRepository userRepository;
    private final PolicyMapper policyMapper;

    // 정책 목록 조회

    /** 정책 목록 조회. 테이블 전체를 메모리로 올리지 않도록 항상 페이지 단위로 읽는다. */
    @LogExecutionTime
    public List<PolicyDto> getAllPolicies(int page, int size) {
        log.info("전체 정책 목록 조회 - page={}, size={}", page, size);

        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return policyRepository.findAll(pageable).getContent().stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    // 정책 상세 조회
    @LogExecutionTime
    @Cacheable(cacheNames = CacheNames.POLICY, key = "#policyId")
    public PolicyDto getPolicyById(Long policyId) {
        log.info("정책 상세 조회: 정책ID={}", policyId);
        
        Policy policy = policyRepository.findById(policyId)
                .orElseThrow(() -> new PolicyNotFoundException("정책을 찾을 수 없습니다: " + policyId));
        
        return policyMapper.toResponse(policy);
    }

    // 정책 검색
    @LogExecutionTime
    public PolicyListResponse searchPolicies(PolicySearchRequest request) {
        log.info("정책 검색: 키워드={}, 카테고리={}, 지역={}", 
                request.getKeyword(), request.getCategory(), request.getLocation());
        
        Sort sort = SortUtil.createSort(
                request.getSortBy(), 
                request.getSortDirection(), 
                "createdAt", 
                Sort.Direction.DESC
        );
        // size 는 primitive 라 빠지면 0 이 되고 PageRequest.of 가 예외를 낸다.
        int page = com.carecode.core.util.PageRequestUtil.normalizePage(request.getPage());
        int size = com.carecode.core.util.PageRequestUtil.normalizeSize(request.getSize() > 0 ? request.getSize() : null);
        Pageable pageable = PageRequest.of(page, size, sort);
        // 프런트는 지역을 location 으로 보낸다. city 만 보던 탓에 지역 조건이 무시됐다.
        String region = request.getLocation() != null && !request.getLocation().isBlank()
                ? request.getLocation().trim()
                : (request.getCity() != null && !request.getCity().isBlank() ? request.getCity().trim() : null);
        String keyword = request.getKeyword() != null && !request.getKeyword().isBlank() ? request.getKeyword().trim() : null;
        String category = request.getCategory() != null && !request.getCategory().isBlank() ? request.getCategory().trim() : null;
        
        Page<Policy> policyPage = policyRepository.findBySearchCriteria(
                keyword,
                category,
                region,
                null,
                null,
                pageable
        );
        
        List<PolicyDto> policies = policyPage.getContent().stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());

        
        return PolicyListResponse.builder()
                .policies(policies)
                .totalElements(policyPage.getTotalElements())
                .totalCount(policyPage.getTotalElements())
                .currentPage(policyPage.getNumber())
                .pageSize(policyPage.getSize())
                .totalPages(policyPage.getTotalPages())
                .hasNext(policyPage.hasNext())
                .hasPrevious(policyPage.hasPrevious())
                .category(request.getCategory())
                .city(region)
                .district(request.getDistrict())
                .build();
    }

    // 카테고리별 정책 조회
    @LogExecutionTime
    public List<PolicyDto> getPoliciesByCategory(String category) {
        log.info("카테고리별 정책 조회: 카테고리={}", category);
        
        List<Policy> policies = policyRepository.findByPolicyType(category);
        return policies.stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    // 지역별 정책 조회
    @LogExecutionTime
    public List<PolicyDto> getPoliciesByLocation(String location) {
        log.info("지역별 정책 조회: 지역={}", location);
        
        List<Policy> policies = policyRepository.findByTargetRegion(location);
        return policies.stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    // 연령대별 정책 조회
    @LogExecutionTime
    public List<PolicyDto> getPoliciesByAgeRange(int minAge, int maxAge) {
        log.info("연령대별 정책 조회: 최소연령={}, 최대연령={}", minAge, maxAge);
        
        List<Policy> policies = policyRepository.findByAgeRange(minAge, maxAge);
        return policies.stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    // 인기 정책 조회 (우선순위 기준)
    @LogExecutionTime
    @Cacheable(cacheNames = CacheNames.POLICY_LISTS, key = "'popular:' + #limit",
            condition = "#limit <= T(com.carecode.core.config.CacheNames).MAX_CACHED_LIST_SIZE")
    public List<PolicyDto> getPopularPolicies(int limit) {
        log.info("인기 정책 조회: 제한={}", limit);
        
        Pageable pageable = PageRequest.of(0, limit);
        List<Policy> policies = policyRepository.findPopularPolicies(pageable);
        return policies.stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    // 최신 정책 조회
    @LogExecutionTime
    @Cacheable(cacheNames = CacheNames.POLICY_LISTS, key = "'latest:' + #limit",
            condition = "#limit <= T(com.carecode.core.config.CacheNames).MAX_CACHED_LIST_SIZE")
    public List<PolicyDto> getLatestPolicies(int limit) {
        log.info("최신 정책 조회: 제한={}", limit);
        
        Pageable pageable = PageRequest.of(0, limit);
        List<Policy> policies = policyRepository.findLatestPolicies(pageable);
        return policies.stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public void incrementViewCount(Long policyId) {
        log.info("정책 조회수 증가: 정책ID={}", policyId);
        if (!policyRepository.existsById(policyId)) {
            throw new PolicyNotFoundException("정책을 찾을 수 없습니다: " + policyId);
        }
        // Redis 에 모았다가 1분마다 DB 에 더한다. Redis 를 못 쓰면 바로 더한다.
        if (viewCountBuffer.increment(PolicyViewCountSink.TYPE, policyId).isEmpty()) {
            policyRepository.addViewCount(policyId, 1);
        }
    }

    // 정책 카테고리 목록 조회
    @LogExecutionTime
    @Cacheable(cacheNames = CacheNames.POLICY_LISTS, key = "'categories'")
    public List<String> getPolicyCategories() {
        log.info("정책 카테고리 목록 조회");
        // 전체 정책을 메모리로 올려 distinct 하던 것을 DB DISTINCT 쿼리로 대체
        return policyRepository.findDistinctPolicyTypes();
    }

    // 정책 통계 조회
    @LogExecutionTime
    @Cacheable(cacheNames = CacheNames.STATISTICS, key = "'policy'")
    public PolicyStatsSimpleResponse getPolicyStats() {
        long totalPolicies = policyRepository.count();
        long totalViews = policyRepository.getTotalViewCount();
        List<PolicyCategoryStatsResponse> categoryStats = policyRepository.getCategoryStats();

        return PolicyStatsSimpleResponse.builder()
                .totalPolicies(totalPolicies)
                .totalViews(totalViews)
                .categoryStats(categoryStats)
                .build();
    }

    // 아이 연령별 정책 조회
    @LogExecutionTime
    public List<PolicyDto> getPoliciesByChildAge(Integer childAge) {
        log.info("아이 연령별 정책 조회: 아이 연령={}", childAge);
        
        List<Policy> policies = policyRepository.findByChildAge(childAge);
        return policies.stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    // 신청 기간이 유효한 정책 조회
    @LogExecutionTime
    public List<PolicyDto> getActivePoliciesByDate() {
        log.info("신청 기간이 유효한 정책 조회");
        
        List<Policy> policies = policyRepository.findActivePoliciesByDate(java.time.LocalDate.now());
        return policies.stream()
                .map(policyMapper::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public PolicyBookmarkResponse addBookmark(String userIdOrEmail, Long policyId) {
        User user = resolveUser(userIdOrEmail);
        Policy policy = policyRepository.findById(policyId)
                .orElseThrow(() -> new PolicyNotFoundException("정책을 찾을 수 없습니다: " + policyId));

        PolicyBookmark bookmark = policyBookmarkRepository.findByUserAndPolicy(user, policy)
                .orElseGet(() -> policyBookmarkRepository.save(
                        PolicyBookmark.builder().user(user).policy(policy).build()
                ));

        return toBookmarkResponse(bookmark);
    }

    @Transactional(readOnly = true)
    public List<PolicyBookmarkResponse> getBookmarks(String userIdOrEmail) {
        User user = resolveUser(userIdOrEmail);
        return policyBookmarkRepository.findByUserOrderByCreatedAtDesc(user).stream()
                .map(this::toBookmarkResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public void removeBookmark(String userIdOrEmail, Long policyId) {
        User user = resolveUser(userIdOrEmail);
        Policy policy = policyRepository.findById(policyId)
                .orElseThrow(() -> new PolicyNotFoundException("정책을 찾을 수 없습니다: " + policyId));
        policyBookmarkRepository.deleteByUserAndPolicy(user, policy);
    }

    private User resolveUser(String userIdOrEmail) {
        return userRepository.findByUserId(userIdOrEmail)
                .or(() -> userRepository.findByEmailAndDeletedAtIsNull(userIdOrEmail))
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다: " + userIdOrEmail));
    }

    private PolicyBookmarkResponse toBookmarkResponse(PolicyBookmark bookmark) {
        return PolicyBookmarkResponse.builder()
                .policyId(String.valueOf(bookmark.getPolicy().getId()))
                .userId(bookmark.getUser().getUserId())
                .title(bookmark.getPolicy().getTitle())
                .category(bookmark.getPolicy().getPolicyType())
                .bookmarkedAt(bookmark.getCreatedAt())
                .build();
    }

}