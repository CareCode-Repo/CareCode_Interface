package com.carecode.domain.facility.repository;

import com.carecode.domain.facility.dto.response.TypeStats;
import com.carecode.domain.facility.entity.CareFacility;
import com.carecode.domain.facility.entity.FacilityType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 육아 시설 리포지토리 인터페이스 */
@Repository
public interface CareFacilityRepository extends JpaRepository<CareFacility, Long> {

    // 시설 코드로 시설 조회
    Optional<CareFacility> findByFacilityCode(String facilityCode);

    // 시설 유형별 조회
    List<CareFacility> findByFacilityType(FacilityType facilityType);

    // 지역별 시설 조회
    List<CareFacility> findByAddressContaining(String region);

    /**
     * 입소 후보. 지역 안에서 아이 나이를 받아 주는, 운영 중인 시설.
     *
     * <p>연령은 <b>개월</b>로 받는다. 이 저장소의 다른 연령 쿼리와 같은 단위여야 호출부가 헷갈리지
     * 않는다 — 한 곳만 단위가 달랐다가 돌 지난 아이 전부에게 신생아 정책이 추천된 적이 있다
     * (docs/quality/architecture-rules.md).
     *
     * <p>다만 AGE_RANGE_MIN/MAX 의 단위는 <b>확정된 바 없다</b>. V1__baseline.sql 주석은 '최소 나이'
     * 지만 이 값을 채우는 코드가 아직 없어서(동기화·마이그레이션 모두) 실제 데이터로 확인할 수 없다.
     * NULL 은 "연령 제한 없음" 으로 보므로 지금은 조건이 사실상 없는 것과 같다. 이 컬럼을 채우는
     * 사람이 단위를 정하고 호출부를 함께 고쳐야 한다.
     */
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true "
            + "AND cf.address LIKE CONCAT('%', :region, '%') "
            + "AND (cf.ageRangeMin IS NULL OR cf.ageRangeMin <= :ageMonths) "
            + "AND (cf.ageRangeMax IS NULL OR cf.ageRangeMax >= :ageMonths)")
    List<CareFacility> findAdmissionCandidates(@Param("region") String region,
                                               @Param("ageMonths") int ageMonths,
                                               Pageable pageable);

    // 연령 범위에 해당하는 시설 조회
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true AND " +
           "((cf.ageRangeMin IS NULL OR cf.ageRangeMin <= :childAge) AND " +
           "(cf.ageRangeMax IS NULL OR cf.ageRangeMax >= :childAge))")
    List<CareFacility> findByChildAge(@Param("childAge") Integer childAge);

    // 최소 평점 이상의 시설 조회
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true AND cf.rating >= :minRating")
    List<CareFacility> findByMinRating(@Param("minRating") Double minRating);

    // 빈 자리가 있는 시설 조회
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true AND " +
           "cf.availableSpots > 0 AND cf.availableSpots >= :minSpots")
    List<CareFacility> findByAvailableSpots(@Param("minSpots") Integer minSpots);

    // 등록금 범위로 시설 조회
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true AND " +
           "cf.tuitionFee <= :maxFee")
    List<CareFacility> findByMaxTuitionFee(@Param("maxFee") Integer maxFee);

    // 키워드로 시설 검색\
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true AND " +
           "(cf.name LIKE %:keyword% OR cf.address LIKE %:keyword%)")
    List<CareFacility> searchByKeyword(@Param("keyword") String keyword);

    // 거리 기반 시설 검색 (위도/경도 기준)
    @Query(value = "SELECT cf.*, " +
           "(6371 * acos(cos(radians(:latitude)) * cos(radians(cf.latitude)) * " +
           "cos(radians(cf.longitude) - radians(:longitude)) + " +
           "sin(radians(:latitude)) * sin(radians(cf.latitude)))) AS distance " +
           "FROM care_facilities cf " +
           "WHERE cf.is_active = true " +
           "HAVING distance <= :radiusKm " +
           "ORDER BY distance", nativeQuery = true)
    List<CareFacility> findByLocationAndRadius(@Param("latitude") Double latitude,
                                              @Param("longitude") Double longitude,
                                              @Param("radiusKm") Double radiusKm);

    // 복합 조건으로 시설 검색
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true " +
           "AND (:facilityType IS NULL OR cf.facilityType = :facilityType) " +
           "AND (:isPublic IS NULL OR cf.isPublic = :isPublic) " +
           "AND (:subsidyAvailable IS NULL OR cf.subsidyAvailable = :subsidyAvailable) " +
           "AND (:minRating IS NULL OR cf.rating >= :minRating) " +
           "AND (:minAvailableSpots IS NULL OR cf.availableSpots >= :minAvailableSpots) " +
           "AND (:maxTuitionFee IS NULL OR cf.tuitionFee <= :maxTuitionFee) " +
           "AND ((:childAge IS NULL) OR " +
           "((cf.ageRangeMin IS NULL OR cf.ageRangeMin <= :childAge) AND " +
           "(cf.ageRangeMax IS NULL OR cf.ageRangeMax >= :childAge))) " +
           "ORDER BY cf.rating DESC, cf.reviewCount DESC")
    List<CareFacility> searchFacilities(@Param("facilityType") FacilityType facilityType,
                                       @Param("isPublic") Boolean isPublic,
                                       @Param("subsidyAvailable") Boolean subsidyAvailable,
                                       @Param("minRating") Double minRating,
                                       @Param("minAvailableSpots") Integer minAvailableSpots,
                                       @Param("maxTuitionFee") Integer maxTuitionFee,
                                       @Param("childAge") Integer childAge);

    long countByIsActiveTrue();

    // 전체 조회수 합계 조회
    @Query("SELECT COALESCE(SUM(cf.viewCount), 0) FROM CareFacility cf WHERE cf.isActive = true")
    long getTotalViewCount();

    // 시설 유형별 통계 조회
    @Query("SELECT new com.carecode.domain.facility.dto.response.TypeStats(" +
           "cf.facilityType, COUNT(cf), COALESCE(AVG(cf.rating), 0.0), COALESCE(SUM(cf.viewCount), 0)) " +
           "FROM CareFacility cf WHERE cf.isActive = true " +
           "GROUP BY cf.facilityType")
    List<TypeStats> getTypeStats();

    // 연령대별 시설 조회
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true AND " +
           "cf.ageRangeMin <= :maxAge AND cf.ageRangeMax >= :minAge")
    List<CareFacility> findByAgeRange(@Param("minAge") int minAge, @Param("maxAge") int maxAge);

    // 운영 시간별 시설 조회
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true AND " +
           "cf.operatingHours LIKE %:operatingHours%")
    List<CareFacility> findByOperatingHours(@Param("operatingHours") String operatingHours);

    // 인기 시설 조회 (평점 기준)
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true " +
           "ORDER BY cf.rating DESC, cf.reviewCount DESC")
    List<CareFacility> findPopularFacilities(org.springframework.data.domain.Pageable pageable);

    // 신규 시설 조회
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true " +
           "ORDER BY cf.createdAt DESC")
    List<CareFacility> findNewFacilities(org.springframework.data.domain.Pageable pageable);

    /** 반경 내 시설 조회. 바운딩 박스로 후보를 좁힌 뒤 정확한 거리를 계산한다. */
    @Query(value = "SELECT cf.* FROM ("
           + "  SELECT c.*, (6371 * acos(LEAST(1, "
           + "    cos(radians(:latitude)) * cos(radians(c.LATITUDE)) * "
           + "    cos(radians(c.LONGITUDE) - radians(:longitude)) + "
           + "    sin(radians(:latitude)) * sin(radians(c.LATITUDE))))) AS distance "
           + "  FROM TBL_CARE_FACILITIES c "
           + "  WHERE c.IS_ACTIVE = true "
           + "    AND c.LATITUDE BETWEEN :minLat AND :maxLat "
           + "    AND c.LONGITUDE BETWEEN :minLng AND :maxLng"
           + ") cf WHERE cf.distance <= :radius ORDER BY cf.distance",
           nativeQuery = true)
    List<CareFacility> findWithinBoundingBox(@Param("latitude") double latitude,
                                             @Param("longitude") double longitude,
                                             @Param("radius") double radius,
                                             @Param("minLat") double minLat,
                                             @Param("maxLat") double maxLat,
                                             @Param("minLng") double minLng,
                                             @Param("maxLng") double maxLng);

    /** 좌표가 없어 반경 검색에 잡히지 않는 시설. 지오코딩 대상이다. */
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true "
            + "AND (cf.latitude IS NULL OR cf.longitude IS NULL) "
            + "AND cf.address IS NOT NULL AND cf.address <> ''")
    List<CareFacility> findMissingCoordinates(Pageable pageable);

    @Query("SELECT COUNT(cf) FROM CareFacility cf WHERE cf.isActive = true "
            + "AND (cf.latitude IS NULL OR cf.longitude IS NULL) "
            + "AND cf.address IS NOT NULL AND cf.address <> ''")
    long countMissingCoordinates();

    /** 전문 검색. LIKE '%키워드%' 와 달리 인덱스를 타고 관련도 순으로 정렬된다. */
    @Query(value = "SELECT * FROM TBL_CARE_FACILITIES "
           + "WHERE IS_ACTIVE = true "
           + "AND MATCH(NAME, ADDRESS) AGAINST (:keyword IN NATURAL LANGUAGE MODE)",
           countQuery = "SELECT COUNT(*) FROM TBL_CARE_FACILITIES "
           + "WHERE IS_ACTIVE = true "
           + "AND MATCH(NAME, ADDRESS) AGAINST (:keyword IN NATURAL LANGUAGE MODE)",
           nativeQuery = true)
    Page<CareFacility> searchByFullText(@Param("keyword") String keyword, Pageable pageable);

    // 검색 조건으로 시설 검색 (페이징)
    @Query("SELECT cf FROM CareFacility cf WHERE cf.isActive = true " +
           "AND (:keyword IS NULL OR cf.name LIKE %:keyword% OR cf.address LIKE %:keyword%) " +
           "AND (:facilityType IS NULL OR cf.facilityType = :facilityType) " +
           "AND (:address IS NULL OR cf.address LIKE %:address%)")
    Page<CareFacility> findBySearchCriteria(@Param("keyword") String keyword,
                                            @Param("facilityType") FacilityType facilityType,
                                            @Param("address") String address, Pageable pageable);

    // ID로 시설 조회 (Reviews와 함께)
    @Query("SELECT cf FROM CareFacility cf LEFT JOIN FETCH cf.reviews WHERE cf.id = :id")
    Optional<CareFacility> findByIdWithReviews(@Param("id") Long id);

    /** 조회수를 DB 에서 원자적으로 증가시킨다 (lost update 방지). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CareFacility cf SET cf.viewCount = COALESCE(cf.viewCount, 0) + 1 WHERE cf.id = :facilityId")
    int incrementViewCount(@Param("facilityId") Long facilityId);

    /**
     * 시설 행을 쓰기 잠금으로 읽는다. 예약 검증을 시설 단위로 줄 세우는 데 쓴다.
     *
     * <p>예전에는 겹치는 예약을 세는 COUNT 쿼리에 잠금을 걸었다. 겹치는 예약이 0건이면 잠글 행이
     * 없어서, REPEATABLE READ 에서는 갭 락끼리 데드락이 나 한쪽이 500 으로 끝났고, READ COMMITTED
     * 로 바꾸면 그대로 이중 예약이 됐다. 항상 존재하는 시설 행을 잠그면 격리 수준과 무관하게
     * 같은 시설의 예약 검증이 하나씩 진행된다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cf FROM CareFacility cf WHERE cf.id = :facilityId")
    Optional<CareFacility> lockById(@Param("facilityId") Long facilityId);

    /** 평점·리뷰 수를 리뷰 테이블에서 한 번에 다시 계산한다. 엔티티 전체를 다시 쓰지 않는다. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE CareFacility cf SET "
            + "cf.rating = (SELECT COALESCE(AVG(r.rating), 0.0) FROM Review r WHERE r.careFacility.id = :facilityId), "
            + "cf.reviewCount = (SELECT COUNT(r) FROM Review r WHERE r.careFacility.id = :facilityId) "
            + "WHERE cf.id = :facilityId")
    int refreshRatingFromReviews(@Param("facilityId") Long facilityId);
} 