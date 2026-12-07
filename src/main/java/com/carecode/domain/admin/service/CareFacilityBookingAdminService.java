package com.carecode.domain.admin.service;

import com.carecode.core.annotation.LogExecutionTime;
import com.carecode.core.exception.ResourceNotFoundException;
import com.carecode.domain.admin.dto.AdminBookingDetailResponse;
import com.carecode.domain.admin.dto.AdminBookingListResponse;
import com.carecode.domain.facility.dto.response.StatusDistribution;
import com.carecode.domain.facility.dto.response.TypeDistribution;
import com.carecode.domain.facility.dto.response.FacilityDistribution;
import com.carecode.domain.facility.dto.response.DailyBookingCount;
import com.carecode.domain.admin.dto.AdminBookingSearchRequest;
import com.carecode.domain.admin.dto.AdminBookingSearchResponse;
import com.carecode.domain.admin.dto.AdminStatusUpdateRequest;
import com.carecode.domain.admin.dto.AdminBookingStatsResponse;
import com.carecode.domain.facility.entity.CareFacilityBooking;
import com.carecode.domain.facility.app.CareFacilityBookingStore;
import com.carecode.domain.user.entity.User;
import com.carecode.domain.user.app.UserStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/** 관리자용 육아 시설 예약 서비스 클래스 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CareFacilityBookingAdminService {

    private final CareFacilityBookingStore careFacilityBookingStore;
    private final UserStore userStore;

    // 전체 예약 목록 조회 (페이징)
    @LogExecutionTime
    public AdminBookingSearchResponse getAllBookings(
        AdminBookingSearchRequest request) {

        Pageable pageable = PageRequest.of(
                request.getPage() != null ? request.getPage() : 0,
                request.getSize() != null ? request.getSize() : 20,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        Page<CareFacilityBooking> bookingPage = careFacilityBookingStore.findAll(pageable);

        List<AdminBookingListResponse> bookings = bookingPage.getContent().stream()
                .map(this::convertToAdminListResponse)
                .collect(Collectors.toList());

        return AdminBookingSearchResponse.builder()
                .bookings(bookings)
                .totalElements(bookingPage.getTotalElements())
                .totalPages(bookingPage.getTotalPages())
                .currentPage(bookingPage.getNumber())
                .pageSize(bookingPage.getSize())
                .hasNext(bookingPage.hasNext())
                .hasPrevious(bookingPage.hasPrevious())
                .build();
                    
    }

    // 조건별 예약 검색
    @LogExecutionTime
    public AdminBookingSearchResponse searchBookings(AdminBookingSearchRequest request) {

        Pageable pageable = PageRequest.of(
                request.getPage() != null ? request.getPage() : 0,
                request.getSize() != null ? request.getSize() : 20,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        // String을 enum으로 변환
        CareFacilityBooking.BookingType bookingType = null;
        if (request.getBookingType() != null && !request.getBookingType().trim().isEmpty()) {
            try {
                bookingType = CareFacilityBooking.BookingType.valueOf(request.getBookingType().toUpperCase());
            } catch (IllegalArgumentException e) {
                log.warn("유효하지 않은 예약 타입: {}", request.getBookingType());
            }
        }

        CareFacilityBooking.BookingStatus status = null;
        if (request.getStatus() != null && !request.getStatus().trim().isEmpty()) {
            try {
                status = CareFacilityBooking.BookingStatus.valueOf(request.getStatus().toUpperCase());
            } catch (IllegalArgumentException e) {
                log.warn("유효하지 않은 예약 상태: {}", request.getStatus());
            }
        }

        // 검색 조건에 따른 쿼리 실행
        Page<CareFacilityBooking> bookingPage = careFacilityBookingStore.findBySearchCriteria(
                request.getFacilityId(),
                request.getUserId(),
                bookingType,
                status,
                request.getStartDate(),
                request.getEndDate(),
                request.getKeyword(),
                pageable
        );

        List<AdminBookingListResponse> bookings = bookingPage.getContent().stream()
                .map(this::convertToAdminListResponse)
                .collect(Collectors.toList());

        return AdminBookingSearchResponse.builder()
                .bookings(bookings)
                .totalElements(bookingPage.getTotalElements())
                .totalPages(bookingPage.getTotalPages())
                .currentPage(bookingPage.getNumber())
                .pageSize(bookingPage.getSize())
                .hasNext(bookingPage.hasNext())
                .hasPrevious(bookingPage.hasPrevious())
                .build();
    }

    // 예약 상세 조회
    @LogExecutionTime
    public AdminBookingDetailResponse getBookingDetail(Long bookingId) {
        CareFacilityBooking booking = careFacilityBookingStore.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("예약을 찾을 수 없습니다: " + bookingId));

        return convertToAdminDetailResponse(booking);
    }

    // 예약 상태 변경
    @LogExecutionTime
    @Transactional
    public AdminBookingDetailResponse updateBookingStatus(Long bookingId,
                                                                                 AdminStatusUpdateRequest request) {
            CareFacilityBooking booking = careFacilityBookingStore.findById(bookingId)
                    .orElseThrow(() -> new ResourceNotFoundException("예약을 찾을 수 없습니다: " + bookingId));
            
            // 없는 상태면 valueOf 가 IllegalArgumentException 을 던져 500 이 됐다. 400 으로 돌려준다.
            CareFacilityBooking.BookingStatus newStatus;
            try {
                newStatus = CareFacilityBooking.BookingStatus.valueOf(request.getStatus());
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new com.carecode.core.exception.BusinessException(
                        com.carecode.core.exception.ErrorCode.INVALID_INPUT, "알 수 없는 예약 상태입니다: " + request.getStatus());
            }
            
            switch (newStatus) {
                case CONFIRMED -> booking.confirm();
                case COMPLETED -> booking.complete();
                case CANCELLED -> booking.cancel(request.getReason() != null ? request.getReason() : "관리자에 의해 취소됨");
                case REJECTED -> booking.reject(request.getReason() != null ? request.getReason() : "관리자에 의해 반려됨");
                default -> booking.setStatus(newStatus);
            }
            
            CareFacilityBooking savedBooking = careFacilityBookingStore.save(booking);
            return convertToAdminDetailResponse(savedBooking);
    }

    // 예약 삭제
    @LogExecutionTime
    @Transactional
    public void deleteBooking(Long bookingId) {
        CareFacilityBooking booking = careFacilityBookingStore.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("예약을 찾을 수 없습니다: " + bookingId));

        careFacilityBookingStore.delete(booking);
    }

    // 예약 통계 조회
    @LogExecutionTime
    public AdminBookingStatsResponse getBookingStats() {
        // 전체 통계
        long totalBookings = careFacilityBookingStore.count();
        long pendingBookings = careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.PENDING);
        long confirmedBookings = careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.CONFIRMED);
        long completedBookings = careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.COMPLETED);
        long cancelledBookings = careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.CANCELLED);

        // 기간별 통계
        long todayBookings = careFacilityBookingStore.countTodayBookings();
        long thisWeekBookings = careFacilityBookingStore.countThisWeekBookings();
        long thisMonthBookings = careFacilityBookingStore.countThisMonthBookings();

        // 완료율 계산
        double averageCompletionRate = totalBookings > 0 ?
                (double) completedBookings / totalBookings * 100 : 0.0;

        // 상태별 분포
        List<StatusDistribution> statusDistribution = getStatusDistribution();

        // 타입별 분포
        List<TypeDistribution> typeDistribution = getTypeDistribution();

        // 시설별 분포
        List<FacilityDistribution> facilityDistribution = getFacilityDistribution();

        // 일별 예약 수
        List<DailyBookingCount> dailyBookingCounts = getDailyBookingCounts();

        return AdminBookingStatsResponse.builder()
                .totalBookings(totalBookings)
                .pendingBookings(pendingBookings)
                .confirmedBookings(confirmedBookings)
                .completedBookings(completedBookings)
                .cancelledBookings(cancelledBookings)
                .todayBookings(todayBookings)
                .thisWeekBookings(thisWeekBookings)
                .thisMonthBookings(thisMonthBookings)
                .averageCompletionRate(averageCompletionRate)
                .statusDistribution(statusDistribution)
                .typeDistribution(typeDistribution)
                .facilityDistribution(facilityDistribution)
                .dailyBookingCounts(dailyBookingCounts)
                .build();
    }

    // 상태별 분포 조회
    private List<StatusDistribution> getStatusDistribution() {
        long total = careFacilityBookingStore.count();
        if (total == 0) return List.of();
        
        return List.of(
                createStatusDistribution("PENDING", "대기중", careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.PENDING), total),
                createStatusDistribution("CONFIRMED", "확정", careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.CONFIRMED), total),
                createStatusDistribution("COMPLETED", "완료", careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.COMPLETED), total),
                createStatusDistribution("CANCELLED", "취소됨", careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.CANCELLED), total),
                createStatusDistribution("REJECTED", "반려", careFacilityBookingStore.countByStatus(CareFacilityBooking.BookingStatus.REJECTED), total)
        );
    }

    // 타입별 분포 조회
    private List<TypeDistribution> getTypeDistribution() {
        long total = careFacilityBookingStore.count();
        if (total == 0) return List.of();
        
        return List.of(
                createTypeDistribution("VISIT", "방문", careFacilityBookingStore.countByBookingType(CareFacilityBooking.BookingType.VISIT), total),
                createTypeDistribution("REGULAR", "정기", careFacilityBookingStore.countByBookingType(CareFacilityBooking.BookingType.REGULAR), total),
                createTypeDistribution("TEMPORARY", "임시", careFacilityBookingStore.countByBookingType(CareFacilityBooking.BookingType.TEMPORARY), total)
        );
    }

    // 시설별 분포 조회
    private List<FacilityDistribution> getFacilityDistribution() {
        List<Object[]> facilityStats = careFacilityBookingStore.getFacilityBookingStats();
        long total = careFacilityBookingStore.count();
        
        return facilityStats.stream()
                .map(stat -> FacilityDistribution.builder()
                        .facilityId((Long) stat[0])
                        .facilityName((String) stat[1])
                        .count((Long) stat[2])
                        .percentage(total > 0 ? (double) (Long) stat[2] / total * 100 : 0.0)
                        .build())
                .collect(Collectors.toList());
    }

    // 일별 예약 수 조회
    private List<DailyBookingCount> getDailyBookingCounts() {
        List<Object[]> dailyStats = careFacilityBookingStore.getDailyBookingCounts();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        
        return dailyStats.stream()
                .map(stat -> DailyBookingCount.builder()
                        .date(((LocalDate) stat[0]).format(formatter))
                        .count((Long) stat[1])
                        .build())
                .collect(Collectors.toList());
    }

    // 상태별 분포 생성
    private StatusDistribution createStatusDistribution(String status, String display, long count, long total) {
        return StatusDistribution.builder()
                .status(status)
                .statusDisplay(display)
                .count(count)
                .percentage(total > 0 ? (double) count / total * 100 : 0.0)
                .build();
    }

    // 타입별 분포 생성
    private TypeDistribution createTypeDistribution(String type, String display, long count, long total) {
        return TypeDistribution.builder()
                .bookingType(type)
                .bookingTypeDisplay(display)
                .count(count)
                .percentage(total > 0 ? (double) count / total * 100 : 0.0)
                .build();
    }

    // 관리자용 목록 응답 변환
    private AdminBookingListResponse convertToAdminListResponse(CareFacilityBooking booking) {
        return AdminBookingListResponse.builder()
                .id(booking.getId())
                .facilityId(booking.getFacility().getId())
                .facilityName(booking.getFacility().getName())
                .userId(booking.getUserId())
                .userName(getUserName(booking.getUserId()))
                .childName(booking.getChildName())
                .bookingType(booking.getBookingType().name())
                .status(booking.getStatus().name())
                .startTime(booking.getStartTime())
                .endTime(booking.getEndTime())
                .createdAt(booking.getCreatedAt())
                .build();
    }

    // 관리자용 상세 응답 변환
    private AdminBookingDetailResponse convertToAdminDetailResponse(CareFacilityBooking booking) {
        User user = userStore.findByUserId(booking.getUserId()).orElse(null);
        
        return AdminBookingDetailResponse.builder()
                .id(booking.getId())
                .facilityId(booking.getFacility().getId())
                .facilityName(booking.getFacility().getName())
                .facilityAddress(booking.getFacility().getAddress())
                .facilityPhone(booking.getFacility().getPhone())
                .userId(booking.getUserId())
                .userName(user != null ? user.getName() : "알 수 없음")
                .userEmail(user != null ? user.getEmail() : "알 수 없음")
                .childName(booking.getChildName())
                .childAge(booking.getChildAge())
                .parentName(booking.getParentName())
                .parentPhone(booking.getParentPhone())
                .bookingType(booking.getBookingType().name())
                .bookingTypeDisplay(booking.getBookingType().getDisplayName())
                .status(booking.getStatus().name())
                .statusDisplay(booking.getStatus().getDisplayName())
                .startTime(booking.getStartTime())
                .endTime(booking.getEndTime())
                .actualStartTime(booking.getActualStartTime())
                .actualEndTime(booking.getActualEndTime())
                .specialRequirements(booking.getSpecialRequirements())
                .notes(booking.getNotes())
                .cancellationReason(booking.getCancellationReason())
                .cancelledAt(booking.getCancelledAt())
                .createdAt(booking.getCreatedAt())
                .updatedAt(booking.getUpdatedAt())
                .build();
    }

    // 사용자명 조회
    private String getUserName(String userId) {
        return userStore.findByUserId(userId)
                .map(User::getName)
                .orElse("알 수 없음");
    }
} 