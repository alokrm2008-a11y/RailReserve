package com.railreserve.refund.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.repository.BookingRepository;
import com.railreserve.cancellation.entity.Cancellation;
import com.railreserve.cancellation.entity.CancellationStatus;
import com.railreserve.cancellation.repository.CancellationRepository;
import com.railreserve.payment.entity.PaymentStatus;
import com.railreserve.refund.dto.RefundRetryResponse;
import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.entity.RefundAttemptStatus;
import com.railreserve.refund.entity.RefundStatus;
import com.railreserve.refund.repository.RefundAttemptRepository;
import com.railreserve.refund.repository.RefundRepository;
import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

@Service
public class RefundRetryService {

    private final RefundRepository refundRepository;
    private final RefundAttemptRepository refundAttemptRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final CancellationRepository cancellationRepository;

    public RefundRetryService(
            RefundRepository refundRepository,
            RefundAttemptRepository refundAttemptRepository,
            BookingRepository bookingRepository,
            UserRepository userRepository,
            CancellationRepository cancellationRepository) {

        this.refundRepository = refundRepository;
        this.refundAttemptRepository = refundAttemptRepository;
        this.bookingRepository = bookingRepository;
        this.userRepository = userRepository;
        this.cancellationRepository = cancellationRepository;
    }

    @Transactional
    public RefundRetryResponse retryRefund(
            Long refundId,
            Authentication authentication) {

        // 1. Validate authentication.
        if (authentication == null
                || authentication.getName() == null
                || authentication.getName().isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authentication is required."
            );
        }

        // 2. Resolve the authenticated user.
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Authenticated user not found."
                ));

        // 3. Read the refund to identify its booking.
        // This is an initial read only. The refund is locked again below.
        Refund initialRefund = refundRepository.findById(refundId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Refund not found."
                ));

        Long bookingId = initialRefund.getCancellation()
                .getBookingPassenger()
                .getBooking()
                .getId();

        // 4. Lock booking first.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Booking not found."
                ));

        // 5. Verify ownership.
        if (booking.getUser() == null
                || !booking.getUser().getId().equals(user.getId())) {

            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot retry another user's refund."
            );
        }

        // 6. Lock refund after booking.
        Refund refund = refundRepository.findByIdForUpdate(refundId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Refund not found."
                ));

        Cancellation cancellation = refund.getCancellation();

        // 7. Confirm that the refund still belongs to this booking.
        Long actualBookingId = cancellation
                .getBookingPassenger()
                .getBooking()
                .getId();

        if (!actualBookingId.equals(booking.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Refund-booking relationship changed."
            );
        }

        // 8. Original payment must have succeeded.
        if (refund.getPayment().getPaymentStatus()
                != PaymentStatus.SUCCESS) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Refund cannot be retried because the original payment "
                            + "was not successful."
            );
        }

        // 9. Only FAILED refunds can be retried.
        if (refund.getRefundStatus() != RefundStatus.FAILED) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only failed refunds can be retried."
            );
        }

        // 10. Lock all attempts for this refund.
        // Repository ordering is descending by attempt number.
        List<RefundAttempt> attempts =
                refundAttemptRepository.findByRefundIdForUpdate(refundId);

        if (attempts.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "No previous refund attempt exists. "
                            + "Manual reconciliation is required."
            );
        }

        // 11. Inspect the latest attempt.
        RefundAttempt latestAttempt = attempts.get(0);

        if (latestAttempt.getAttemptStatus()
                != RefundAttemptStatus.FAILED) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The latest refund attempt is not in FAILED state. "
                            + "Retry is not allowed."
            );
        }

        // 12. Calculate the next attempt number safely.
        Integer previousAttemptNumber = latestAttempt.getAttemptNumber();

        if (previousAttemptNumber == null
                || previousAttemptNumber == Integer.MAX_VALUE) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Unable to allocate another refund attempt number."
            );
        }

        int nextAttemptNumber = previousAttemptNumber + 1;

        // 13. Create a new attempt with a fresh idempotency key.
        LocalDateTime now = LocalDateTime.now();

        RefundAttempt newAttempt = new RefundAttempt();
        newAttempt.setRefund(refund);
        newAttempt.setAttemptNumber(nextAttemptNumber);
        newAttempt.setIdempotencyKey(UUID.randomUUID().toString());
        newAttempt.setAttemptStatus(RefundAttemptStatus.INITIATED);
        newAttempt.setRequestedAt(now);

        // 14. Reopen the refund and cancellation workflow.
        refund.setRefundStatus(RefundStatus.INITIATED);
        refund.setCompletedAt(null);

        cancellation.setStatus(CancellationStatus.INITIATED);

        // 15. Persist all changes in the same transaction.
        refundRepository.save(refund);
        cancellationRepository.save(cancellation);

        RefundAttempt savedAttempt =
                refundAttemptRepository.save(newAttempt);

        // No gateway call is made inside this transaction.
        return new RefundRetryResponse(
                refund.getId(),
                savedAttempt.getId(),
                savedAttempt.getAttemptNumber(),
                refund.getRefundStatus().name(),
                savedAttempt.getAttemptStatus().name(),
                "Refund retry attempt created successfully. "
                        + "Gateway processing is pending."
        );
    }
}