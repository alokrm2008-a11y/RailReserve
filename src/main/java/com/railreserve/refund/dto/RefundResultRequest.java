package com.railreserve.refund.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class RefundResultRequest {

    @NotNull(message = "Refund success status is required.")
    private Boolean success;

    @NotBlank(message = "Refund reference is required.")
    private String refundReference;

    public RefundResultRequest() {
    }

    public Boolean getSuccess() {
        return success;
    }

    public void setSuccess(Boolean success) {
        this.success = success;
    }

    public String getRefundReference() {
        return refundReference;
    }

    public void setRefundReference(String refundReference) {
        this.refundReference = refundReference;
    }
}