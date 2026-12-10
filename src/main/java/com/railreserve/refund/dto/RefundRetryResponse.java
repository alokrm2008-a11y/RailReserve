package com.railreserve.refund.dto;

public class RefundRetryResponse {

    private Long refundId;
    private Long attemptId;
    private Integer attemptNumber;
    private String refundStatus;
    private String attemptStatus;
    private String message;

    public RefundRetryResponse(
            Long refundId,
            Long attemptId,
            Integer attemptNumber,
            String refundStatus,
            String attemptStatus,
            String message) {

        this.refundId = refundId;
        this.attemptId = attemptId;
        this.attemptNumber = attemptNumber;
        this.refundStatus = refundStatus;
        this.attemptStatus = attemptStatus;
        this.message = message;
    }

    public Long getRefundId() {
        return refundId;
    }

    public Long getAttemptId() {
        return attemptId;
    }

    public Integer getAttemptNumber() {
        return attemptNumber;
    }

    public String getRefundStatus() {
        return refundStatus;
    }

    public String getAttemptStatus() {
        return attemptStatus;
    }

    public String getMessage() {
        return message;
    }
}