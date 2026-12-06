package com.carecode.domain.facility.app;

import com.carecode.domain.facility.entity.CareFacilityBooking;
import com.carecode.domain.facility.repository.CareFacilityBookingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 다른 도메인이 시설 예약 데이터를 읽고 쓰는 입구. CareFacilityBookingRepository 는 facility 도메인 안에서만 쓴다.
 *
 * <p>다른 도메인이 쓰는 연산만 연다. 소유권·소프트 삭제 같은 규칙을 더해야 할 때 고칠 곳이 여기 한 곳이 된다.
 */
@Component
@RequiredArgsConstructor
public class CareFacilityBookingStore {

    private final CareFacilityBookingRepository repository;

    public Optional<CareFacilityBooking> findById(Long id) {
        return repository.findById(id);
    }

    public CareFacilityBooking save(CareFacilityBooking entity) {
        return repository.save(entity);
    }

    public void delete(CareFacilityBooking entity) {
        repository.delete(entity);
    }

    public Page<CareFacilityBooking> findAll(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public long count() {
        return repository.count();
    }

    public long countByStatus(CareFacilityBooking.BookingStatus status) {
        return repository.countByStatus(status);
    }

    public long countByBookingType(CareFacilityBooking.BookingType bookingType) {
        return repository.countByBookingType(bookingType);
    }

    public long countTodayBookings() {
        return repository.countTodayBookings();
    }

    public long countThisWeekBookings() {
        return repository.countThisWeekBookings();
    }

    public long countThisMonthBookings() {
        return repository.countThisMonthBookings();
    }

    public Page<CareFacilityBooking> findBySearchCriteria(Long facilityId, String userId,
                                                          CareFacilityBooking.BookingType bookingType,
                                                          CareFacilityBooking.BookingStatus status,
                                                          LocalDateTime startDate, LocalDateTime endDate,
                                                          String keyword, Pageable pageable) {
        return repository.findBySearchCriteria(facilityId, userId, bookingType, status, startDate, endDate, keyword, pageable);
    }

    public List<Object[]> getFacilityBookingStats() {
        return repository.getFacilityBookingStats();
    }

    public List<Object[]> getDailyBookingCounts() {
        return repository.getDailyBookingCounts();
    }
}
