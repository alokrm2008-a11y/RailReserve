package com.railreserve.booking.entity;

public enum BookingStatus {
    PENDING_PAYMENT,
    CONFIRMED,
    PARTIALLY_CANCELLED,
    CANCELLED,
    PAYMENT_FAILED,
    EXPIRED
}