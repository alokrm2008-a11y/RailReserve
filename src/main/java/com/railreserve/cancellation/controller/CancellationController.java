
package com.railreserve.cancellation.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.railreserve.cancellation.dto.CancellationRequest;
import com.railreserve.cancellation.dto.CancellationResponse;
import com.railreserve.cancellation.service.CancellationService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/bookings")
public class CancellationController {

    private final CancellationService cancellationService;

    public CancellationController(
            CancellationService cancellationService) {
        this.cancellationService = cancellationService;
    }

    @PostMapping("/{bookingId}/passengers/{passengerId}/cancel")
    public ResponseEntity<CancellationResponse> cancelPassenger(
            @PathVariable Long bookingId,
            @PathVariable Long passengerId,
            @Valid @RequestBody(required = false)
                    CancellationRequest request,
            Authentication authentication) {

        CancellationResponse response =
                cancellationService.cancelPassenger(
                        bookingId,
                        passengerId,
                        request,
                        authentication
                );

        return ResponseEntity
                .status(HttpStatus.OK)
                .body(response);
    }
}
