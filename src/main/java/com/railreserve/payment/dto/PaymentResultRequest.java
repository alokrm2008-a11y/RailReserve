package com.railreserve.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class PaymentResultRequest {

    @NotNull(message = "Payment success status is required.")
    private Boolean success;

    @NotBlank(message = "Transaction reference is required.")
    private String transactionReference;

    public PaymentResultRequest() {
    }

    public Boolean getSuccess() {
        return success;
    }

    public void setSuccess(Boolean success) {
        this.success = success;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public void setTransactionReference(String transactionReference) {
        this.transactionReference = transactionReference;
    }
}