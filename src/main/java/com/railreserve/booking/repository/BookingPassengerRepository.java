package com.railreserve.booking.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.enums.PassengerReservationStatus;

public interface BookingPassengerRepository
        extends JpaRepository<BookingPassenger, Long> {

    List<BookingPassenger> findByBooking_Id(Long bookingId);

    List<BookingPassenger> findByBooking_IdAndReservationStatus(
            Long bookingId,
            PassengerReservationStatus status
    );

    long countByBooking_Id(Long bookingId);
}
