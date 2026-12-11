
package com.railreserve.booking.controller;

import com.railreserve.booking.dto.BookingRequest;
import com.railreserve.booking.dto.BookingResponse;
import com.railreserve.booking.service.BookingService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping
    public ResponseEntity<BookingResponse> createBooking(
            @RequestBody BookingRequest request,
            Authentication authentication) {

        String authenticatedEmail = authentication.getName();

        BookingResponse response =
                bookingService.createBooking(request, authenticatedEmail);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }
}
