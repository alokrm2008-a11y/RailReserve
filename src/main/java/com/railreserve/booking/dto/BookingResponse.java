package com.railreserve.booking.dto;

import java.math.BigDecimal;

public class BookingResponse {

    private Long bookingId;
    private String pnr;
    private String bookingStatus;
    private BigDecimal totalFare;
    private String currency;
    private String message;

    public BookingResponse(
            Long bookingId,
            String pnr,
            String bookingStatus,
            BigDecimal totalFare,
            String currency,
            String message) {

        this.bookingId = bookingId;
        this.pnr = pnr;
        this.bookingStatus = bookingStatus;
        this.totalFare = totalFare;
        this.currency = currency;
        this.message = message;
    }

    public Long getBookingId() {
        return bookingId;
    }

    public String getPnr() {
        return pnr;
    }

    public String getBookingStatus() {
        return bookingStatus;
    }

    public BigDecimal getTotalFare() {
        return totalFare;
    }

    public String getCurrency() {
        return currency;
    }

    public String getMessage() {
        return message;
    }
}
