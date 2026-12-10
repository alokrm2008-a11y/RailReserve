package com.railreserve.payment.dto;

import java.math.BigDecimal;

public class PaymentResponse {

    private Long paymentId;
    private Long bookingId;
    private String pnr;
    private BigDecimal amount;
    private String currency;
    private String paymentMethod;
    private String paymentStatus;
    private String transactionReference;
    private String message;

    public PaymentResponse(
            Long paymentId,
            Long bookingId,
            String pnr,
            BigDecimal amount,
            String currency,
            String paymentMethod,
            String paymentStatus,
            String transactionReference,
            String message) {

        this.paymentId = paymentId;
        this.bookingId = bookingId;
        this.pnr = pnr;
        this.amount = amount;
        this.currency = currency;
        this.paymentMethod = paymentMethod;
        this.paymentStatus = paymentStatus;
        this.transactionReference = transactionReference;
        this.message = message;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public Long getBookingId() {
        return bookingId;
    }

    public String getPnr() {
        return pnr;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getPaymentMethod() {
        return paymentMethod;
    }

    public String getPaymentStatus() {
        return paymentStatus;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public String getMessage() {
        return message;
    }
}