package com.railreserve.refund.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.railreserve.refund.dto.RefundResponse;
import com.railreserve.refund.dto.RefundResultRequest;
import com.railreserve.refund.dto.RefundRetryResponse;
import com.railreserve.refund.service.RefundRetryService;
import com.railreserve.refund.service.RefundService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/refunds")
public class RefundController {

    private final RefundService refundService;
    private final RefundRetryService refundRetryService;

    public RefundController(
            RefundService refundService,
            RefundRetryService refundRetryService) {

        this.refundService = refundService;
        this.refundRetryService = refundRetryService;
    }

    @PostMapping("/{refundId}/attempts/{attemptId}/mock-result")
    public ResponseEntity<RefundResponse> processMockRefundAttemptResult(
            @PathVariable Long refundId,
            @PathVariable Long attemptId,
            @Valid @RequestBody RefundResultRequest request,
            Authentication authentication) {

        RefundResponse response =
                refundService.processMockRefundAttemptResult(
                        refundId,
                        attemptId,
                        request,
                        authentication);

        return ResponseEntity.ok(response);
    }

    @PostMapping("/{refundId}/retry")
    public ResponseEntity<RefundRetryResponse> retryRefund(
            @PathVariable Long refundId,
            Authentication authentication) {

        RefundRetryResponse response =
                refundRetryService.retryRefund(
                        refundId,
                        authentication
                );

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(response);
    }
}