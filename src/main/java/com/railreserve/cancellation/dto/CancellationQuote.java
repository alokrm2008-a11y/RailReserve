package com.railreserve.cancellation.dto;

import java.math.BigDecimal;

public record CancellationQuote(
        BigDecimal originalFare,
        BigDecimal cancellationCharge,
        BigDecimal refundAmount,
        String policyCode,
        String explanation,
        boolean requiresTdr
) {
}