
package com.railreserve.payment.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.railreserve.payment.dto.PaymentRequest;
import com.railreserve.payment.dto.PaymentResponse;
import com.railreserve.payment.dto.PaymentResultRequest;
import com.railreserve.payment.service.PaymentService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/initiate")
    public ResponseEntity<PaymentResponse> initiatePayment(
            @Valid @RequestBody PaymentRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Authentication authentication) {

        PaymentResponse response = paymentService.initiatePayment(
                request,
                authentication,
                idempotencyKey
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }
    
    @PostMapping("/{paymentId}/mock-result")
    public ResponseEntity<PaymentResponse> processMockPaymentResult(
            @PathVariable Long paymentId,
            @Valid @RequestBody PaymentResultRequest request,
            Authentication authentication) {

        PaymentResponse response =
                paymentService.processMockPaymentResult(
                        paymentId,
                        request,
                        authentication
                );

        return ResponseEntity.ok(response);
    }
}
