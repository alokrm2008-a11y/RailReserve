
package com.railreserve.refund.service;

import java.time.LocalDateTime;
import java.util.List;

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
import com.railreserve.refund.dto.RefundResponse;
import com.railreserve.refund.dto.RefundResultRequest;
import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.entity.RefundAttemptStatus;
import com.railreserve.refund.entity.RefundStatus;
import com.railreserve.refund.repository.RefundAttemptRepository;
import com.railreserve.refund.repository.RefundRepository;
import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

@Service
public class RefundService {

    private final RefundRepository refundRepository;
    private final RefundAttemptRepository refundAttemptRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final CancellationRepository cancellationRepository;

    public RefundService(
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
    public RefundResponse processMockRefundAttemptResult(
            Long refundId,
            Long attemptId,
            RefundResultRequest request,
            Authentication authentication) {

        // 1. Validate authentication.
        if (authentication == null
                || authentication.getName() == null
                || authentication.getName().isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authentication is required.");
        }

        // 2. Validate callback request.
        if (request == null
                || request.getSuccess() == null
                || request.getRefundReference() == null
                || request.getRefundReference().isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid refund result and refund reference are required.");
        }

        // 3. Resolve authenticated user.
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Authenticated user not found."));

        // 4. Read refund to determine booking ID.
        Refund initialRefund = refundRepository.findById(refundId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Refund not found."));

        Cancellation initialCancellation =
                initialRefund.getCancellation();

        Long bookingId = initialCancellation
                .getBookingPassenger()
                .getBooking()
                .getId();

        // 5. Lock booking first.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Booking not found."));

        // 6. Verify ownership.
        if (!booking.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot process another user's refund.");
        }

        // 7. Lock refund second.
        Refund refund = refundRepository.findByIdForUpdate(refundId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Refund not found."));

        Cancellation cancellation = refund.getCancellation();

        Long actualBookingId = cancellation
                .getBookingPassenger()
                .getBooking()
                .getId();

        if (!actualBookingId.equals(booking.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Refund-booking relationship changed.");
        }

        // 8. Verify refund reference.
        if (refund.getRefundReference() == null
                || !refund.getRefundReference().equals(
                        request.getRefundReference())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Invalid refund reference.");
        }

        // 9. Original payment must have succeeded.
        if (refund.getPayment().getPaymentStatus()
                != PaymentStatus.SUCCESS) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The original payment was not successful.");
        }

        // 10. Lock the exact attempt.
        RefundAttempt attempt =
                refundAttemptRepository.findByIdForUpdate(attemptId)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Refund attempt not found."));

        // 11. Ensure this attempt belongs to this refund.
        if (attempt.getRefund() == null
                || !attempt.getRefund().getId().equals(refund.getId())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Refund attempt does not belong to this refund.");
        }

        boolean successful = request.getSuccess();

        // 12. Handle duplicate callbacks for this exact attempt.
        if (attempt.getAttemptStatus() == RefundAttemptStatus.SUCCESS
                || attempt.getAttemptStatus() == RefundAttemptStatus.FAILED) {

            boolean sameResult =
                    (successful
                            && attempt.getAttemptStatus()
                                    == RefundAttemptStatus.SUCCESS)
                    || (!successful
                            && attempt.getAttemptStatus()
                                    == RefundAttemptStatus.FAILED);

            if (!sameResult) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "This refund attempt already has a different final result.");
            }

            return toResponse(
                    refund,
                    "This attempt's result was already processed.");
        }

        // 13. Only unresolved normal attempts can receive results.
        if (attempt.getAttemptStatus() != RefundAttemptStatus.INITIATED
                && attempt.getAttemptStatus()
                        != RefundAttemptStatus.PROCESSING) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This attempt cannot receive a result in its current state.");
        }

        // 14. Ensure this is the latest attempt.
        List<RefundAttempt> attempts =
                refundAttemptRepository.findByRefundIdForUpdate(refundId);

        if (attempts.isEmpty()
                || !attempts.get(0).getId().equals(attemptId)) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This is a stale refund attempt. It cannot update the refund.");
        }

        // 15. Refund must still be active.
        if (refund.getRefundStatus() != RefundStatus.INITIATED
                && refund.getRefundStatus() != RefundStatus.PROCESSING) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Refund cannot receive a result in its current state.");
        }

        LocalDateTime now = LocalDateTime.now();

        // 16. Update the exact attempt.
        attempt.setAttemptStatus(
                successful
                        ? RefundAttemptStatus.SUCCESS
                        : RefundAttemptStatus.FAILED);

        attempt.setCompletedAt(now);

        if (successful) {
            attempt.setProviderResponseCode("MOCK_SUCCESS");
            attempt.setFailureReason(null);
        } else {
            attempt.setProviderResponseCode("MOCK_FAILURE");
            attempt.setFailureReason(
                    "Mock refund gateway reported failure.");
        }

        // 17. Update refund and cancellation atomically.
        refund.setRefundStatus(
                successful
                        ? RefundStatus.SUCCESS
                        : RefundStatus.FAILED);

        refund.setCompletedAt(now);

        cancellation.setStatus(
                successful
                        ? CancellationStatus.COMPLETED
                        : CancellationStatus.FAILED);

        refundAttemptRepository.save(attempt);
        refundRepository.save(refund);
        cancellationRepository.save(cancellation);

        return toResponse(
                refund,
                successful
                        ? "Mock refund successful. Cancellation completed."
                        : "Mock refund failed. A retry may be initiated.");
    }

    private RefundResponse toResponse(
            Refund refund,
            String message) {

        Cancellation cancellation = refund.getCancellation();

        return new RefundResponse(
                refund.getId(),
                cancellation.getId(),
                refund.getPayment().getId(),
                refund.getRefundAmount(),
                refund.getRefundStatus().name(),
                refund.getRefundReference(),
                cancellation.getStatus().name(),
                refund.getCompletedAt(),
                message);
    }
}
