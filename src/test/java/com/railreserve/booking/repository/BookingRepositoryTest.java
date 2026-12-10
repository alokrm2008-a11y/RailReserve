package com.railreserve.booking.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.railreserve.booking.entity.Booking;

@SpringBootTest
class BookingRepositoryTest {

    @Autowired
    private BookingRepository repository;

    @Test
    void shouldFindBookingByPnr() {

        Booking booking = repository
                .findByPnr("RRTEST000001")
                .orElseThrow(() ->
                    new AssertionError("Booking not found"));

        System.out.println("===== BOOKING REPOSITORY TEST =====");
        System.out.println("Booking ID: " + booking.getId());
        System.out.println("PNR: " + booking.getPnr());
        System.out.println("Status: " + booking.getBookingStatus());
        System.out.println("Fare: " + booking.getTotalFare());

        assertEquals("RRTEST000001", booking.getPnr());
    }

    @Test
    void shouldFindBookingsByTrainRunId() {

        List<Booking> bookings = repository.findByTrainRun_Id(1L);

        System.out.println("Bookings for Train Run 1: " + bookings.size());

        assertFalse(bookings.isEmpty());
    }
}
