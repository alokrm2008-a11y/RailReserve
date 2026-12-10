package com.railreserve.cancellation.dto;

import jakarta.validation.constraints.Size;

public class CancellationRequest {

    @Size(max = 200, message = "Reason cannot exceed 200 characters.")
    private String reason;

    public CancellationRequest() {
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}