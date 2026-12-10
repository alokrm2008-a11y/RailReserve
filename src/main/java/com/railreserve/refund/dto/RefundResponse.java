package com.railreserve.refund.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class RefundResponse {

    private Long refundId;
    private Long cancellationId;
    private Long paymentId;
    private BigDecimal refundAmount;
    private String refundStatus;
    private String refundReference;
    private String cancellationStatus;
    private LocalDateTime completedAt;
    private String message;

    public RefundResponse(
            Long refundId,
            Long cancellationId,
            Long paymentId,
            BigDecimal refundAmount,
            String refundStatus,
            String refundReference,
            String cancellationStatus,
            LocalDateTime completedAt,
            String message) {

        this.refundId = refundId;
        this.cancellationId = cancellationId;
        this.paymentId = paymentId;
        this.refundAmount = refundAmount;
        this.refundStatus = refundStatus;
        this.refundReference = refundReference;
        this.cancellationStatus = cancellationStatus;
        this.completedAt = completedAt;
        this.message = message;
    }

    public Long getRefundId() {
        return refundId;
    }

    public Long getCancellationId() {
        return cancellationId;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public BigDecimal getRefundAmount() {
        return refundAmount;
    }

    public String getRefundStatus() {
        return refundStatus;
    }

    public String getRefundReference() {
        return refundReference;
    }

    public String getCancellationStatus() {
        return cancellationStatus;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public String getMessage() {
        return message;
    }
}