package com.railreserve.payment.gateway;

import java.math.BigDecimal;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.railreserve.payment.entity.PaymentMethod;

@Component
public class MockPaymentGateway {

    public String createPaymentIntent(
            Long paymentId,
            BigDecimal amount,
            String currency,
            PaymentMethod paymentMethod,
            String idempotencyKey) {

        if (paymentId == null || amount == null
                || currency == null || paymentMethod == null
                || idempotencyKey == null) {

            throw new IllegalArgumentException(
                    "Invalid payment gateway request"
            );
        }

        if (amount.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Payment amount must be positive"
            );
        }

        // Simulated provider transaction reference.
        return "MOCK-" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .toUpperCase();
    }
}