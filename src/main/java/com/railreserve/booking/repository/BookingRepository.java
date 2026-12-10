package com.railreserve.booking.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingStatus;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Optional<Booking> findByPnr(String pnr);

    boolean existsByPnr(String pnr);

    List<Booking> findByUser_Id(Long userId);

    List<Booking> findByTrainRun_Id(Long trainRunId);

    List<Booking> findByTrainRun_IdAndBookingStatus(
            Long trainRunId,
            BookingStatus bookingStatus
    );

    // Serialize payment initiation for the same booking.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :bookingId")
    Optional<Booking> findByIdForUpdate(
            @Param("bookingId") Long bookingId
    );
}