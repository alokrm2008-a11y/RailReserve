package com.railreserve.cancellation.dto;

import java.math.BigDecimal;

public record CancellationResponse(
        Long bookingId,
        String pnr,
        Long passengerId,
        String passengerName,
        String reservationStatus,

        Long cancellationId,
        String cancellationReference,
        String cancellationStatus,

        BigDecimal originalFare,
        BigDecimal cancellationCharge,
        BigDecimal refundAmount,

        String policyCode,
        String policyExplanation,
        boolean requiresTdr,

        Long refundId,
        String refundReference,
        String refundStatus,

        String bookingStatus,
        String message
) {
}