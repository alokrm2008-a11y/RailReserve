
package com.railreserve.refund.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.repository.BookingPassengerRepository;

import com.railreserve.cancellation.entity.Cancellation;
import com.railreserve.cancellation.entity.CancellationStatus;
import com.railreserve.cancellation.repository.CancellationRepository;

import com.railreserve.payment.entity.Payment;

import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.entity.RefundStatus;
import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.entity.RefundAttemptStatus;
import com.railreserve.refund.repository.RefundRepository;
import com.railreserve.refund.repository.RefundAttemptRepository;

@Service
public class RefundRecoveryService {

    private static final String RECOVERY_REASON =
            "PAYMENT_SUCCEEDED_AFTER_SEAT_HOLD_EXPIRY";

    private final BookingPassengerRepository bookingPassengerRepository;
    private final CancellationRepository cancellationRepository;
    private final RefundRepository refundRepository;
    private final RefundAttemptRepository refundAttemptRepository;

    public RefundRecoveryService(
            BookingPassengerRepository bookingPassengerRepository,
            CancellationRepository cancellationRepository,
            RefundRepository refundRepository,
            RefundAttemptRepository refundAttemptRepository) {

        this.bookingPassengerRepository = bookingPassengerRepository;
        this.cancellationRepository = cancellationRepository;
        this.refundRepository = refundRepository;
        this.refundAttemptRepository = refundAttemptRepository;
    }

    /**
     * Creates cancellation and refund records when payment succeeds
     * after the booking's seat holds have expired.
     *
     * This method must execute inside the payment callback transaction,
     * while the booking row is locked.
     */
    @Transactional
    public void createExpiredHoldRefunds(
            Booking booking,
            Payment payment) {

        List<BookingPassenger> passengers =
                bookingPassengerRepository.findByBooking_Id(
                        booking.getId()
                );

        if (passengers.isEmpty()) {
            throw new IllegalStateException(
                    "Cannot recover payment without booking passengers."
            );
        }

        // Calculate the sum of individual passenger fares.
        BigDecimal totalPassengerFare = BigDecimal.ZERO;

        for (BookingPassenger passenger : passengers) {

            if (passenger.getFare() == null
                    || passenger.getFare().compareTo(BigDecimal.ZERO) < 0) {

                throw new IllegalStateException(
                        "Invalid passenger fare for passenger ID: "
                                + passenger.getId()
                );
            }

            totalPassengerFare =
                    totalPassengerFare.add(passenger.getFare());
        }

        // Never create partial refund records for an inconsistent amount.
        if (totalPassengerFare.compareTo(payment.getAmount()) != 0) {
            throw new IllegalStateException(
                    "Passenger fare total does not match successful payment. "
                    + "Manual refund reconciliation is required."
            );
        }

        for (BookingPassenger passenger : passengers) {

            // Check whether recovery was already created for this passenger.
            List<Cancellation> existingCancellations =
                    cancellationRepository.findByBookingPassenger_Id(
                            passenger.getId()
                    );

            Cancellation cancellation = existingCancellations.stream()
                    .filter(existing ->
                            RECOVERY_REASON.equals(existing.getReason()))
                    .findFirst()
                    .orElse(null);

            // Create the cancellation record if it does not exist.
            if (cancellation == null) {

                cancellation = new Cancellation();

                cancellation.setBookingPassenger(passenger);

                cancellation.setCancellationReference(
                        "CAN-" + UUID.randomUUID()
                );

                cancellation.setReason(RECOVERY_REASON);

                cancellation.setRefundAmount(passenger.getFare());

                cancellation.setStatus(
                        CancellationStatus.INITIATED
                );

                cancellation =
                        cancellationRepository.save(cancellation);
            }

            // Do not create another refund for the same cancellation.
            boolean refundAlreadyExists =
                    refundRepository.findByCancellation_Id(
                            cancellation.getId()
                    ).isPresent();

            if (refundAlreadyExists) {
                continue;
            }

            // Create the refund.
            Refund refund = new Refund();

            refund.setCancellation(cancellation);
            refund.setPayment(payment);
            refund.setRefundAmount(passenger.getFare());
            refund.setRefundStatus(RefundStatus.INITIATED);

            refund.setRefundReference(
                    "RFD-" + UUID.randomUUID()
            );

            Refund savedRefund = refundRepository.save(refund);

            // Create the initial refund attempt.
            createInitialAttempt(savedRefund);
        }
    }

    /**
     * Creates attempt number 1 for a newly created refund.
     *
     * The refund and attempt are persisted within the same transaction.
     */
    private void createInitialAttempt(Refund refund) {

        RefundAttempt attempt = new RefundAttempt();

        attempt.setRefund(refund);
        attempt.setAttemptNumber(1);

        attempt.setIdempotencyKey(
                UUID.randomUUID().toString()
        );

        attempt.setAttemptStatus(
                RefundAttemptStatus.INITIATED
        );

        attempt.setRequestedAt(LocalDateTime.now());

        refundAttemptRepository.save(attempt);
    }
}
