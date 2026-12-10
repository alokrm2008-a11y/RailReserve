
package com.railreserve.cancellation.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.entity.BookingStatus;
import com.railreserve.booking.enums.PassengerReservationStatus;
import com.railreserve.booking.repository.BookingPassengerRepository;
import com.railreserve.booking.repository.BookingRepository;

import com.railreserve.cancellation.dto.CancellationQuote;
import com.railreserve.cancellation.dto.CancellationRequest;
import com.railreserve.cancellation.dto.CancellationResponse;
import com.railreserve.cancellation.entity.Cancellation;
import com.railreserve.cancellation.entity.CancellationStatus;
import com.railreserve.cancellation.repository.CancellationRepository;

import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.inventory.repository.RunInventoryControlRepository;
import com.railreserve.inventory.repository.SeatAssignmentRepository;

import com.railreserve.payment.entity.Payment;
import com.railreserve.payment.entity.PaymentStatus;
import com.railreserve.payment.repository.PaymentRepository;

import com.railreserve.queue.service.QueueService;

import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.entity.RefundStatus;
import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.entity.RefundAttemptStatus;
import com.railreserve.refund.repository.RefundRepository;
import com.railreserve.refund.repository.RefundAttemptRepository;

import com.railreserve.train.entity.RouteStop;
import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

@Service
public class CancellationService {

    private final BookingRepository bookingRepository;
    private final BookingPassengerRepository passengerRepository;
    private final UserRepository userRepository;

    private final RunInventoryControlRepository inventoryRepository;
    private final SeatAssignmentRepository seatAssignmentRepository;

    private final PaymentRepository paymentRepository;
    private final CancellationRepository cancellationRepository;
    private final RefundRepository refundRepository;
    private final RefundAttemptRepository refundAttemptRepository;

    private final CancellationPolicyCalculator policyCalculator;
    private final QueueService queueService;

    public CancellationService(
            BookingRepository bookingRepository,
            BookingPassengerRepository passengerRepository,
            UserRepository userRepository,
            RunInventoryControlRepository inventoryRepository,
            SeatAssignmentRepository seatAssignmentRepository,
            PaymentRepository paymentRepository,
            CancellationRepository cancellationRepository,
            RefundRepository refundRepository,
            RefundAttemptRepository refundAttemptRepository,
            CancellationPolicyCalculator policyCalculator,
            QueueService queueService) {

        this.bookingRepository = bookingRepository;
        this.passengerRepository = passengerRepository;
        this.userRepository = userRepository;
        this.inventoryRepository = inventoryRepository;
        this.seatAssignmentRepository = seatAssignmentRepository;
        this.paymentRepository = paymentRepository;
        this.cancellationRepository = cancellationRepository;
        this.refundRepository = refundRepository;
        this.refundAttemptRepository = refundAttemptRepository;
        this.policyCalculator = policyCalculator;
        this.queueService = queueService;
    }

    @Transactional
    public CancellationResponse cancelPassenger(
            Long bookingId,
            Long passengerId,
            CancellationRequest request,
            Authentication authentication) {

        if (authentication == null
                || authentication.getName() == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authentication is required."
            );
        }

        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Authenticated user was not found."
                ));

        // Lock order: booking -> inventory -> passenger assignments.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Booking was not found."
                ));

        if (!booking.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot cancel another user's booking."
            );
        }

        if (booking.getBookingStatus() != BookingStatus.CONFIRMED
                && booking.getBookingStatus()
                        != BookingStatus.PARTIALLY_CANCELLED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only confirmed bookings can be cancelled."
            );
        }

        BookingPassenger passenger = passengerRepository
                .findByBooking_Id(bookingId)
                .stream()
                .filter(p -> p.getId().equals(passengerId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Passenger does not belong to this booking."
                ));

        if (passenger.getReservationStatus()
                == PassengerReservationStatus.CANCELLED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This passenger has already been cancelled."
            );
        }

        PassengerReservationStatus reservationStatus =
                passenger.getReservationStatus();

        if (reservationStatus != PassengerReservationStatus.CONFIRMED
                && reservationStatus != PassengerReservationStatus.RAC
                && reservationStatus != PassengerReservationStatus.WAITING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This passenger's reservation status cannot be cancelled here."
            );
        }

        // Lock the shared inventory coordination row.
        Long trainRunId = booking.getTrainRun().getId();

        inventoryRepository.findByTrainRunIdForUpdate(trainRunId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Inventory control record is missing."
                ));

        // Lock all assignments belonging to this passenger.
        List<SeatAssignment> assignments =
                seatAssignmentRepository.findByPassengerIdForUpdate(
                        passengerId
                );

        List<SeatAssignment> activeConfirmedAssignments =
                assignments.stream()
                        .filter(a -> a.getStatus()
                                == SeatAssignmentStatus.CONFIRMED)
                        .toList();

        String classType = null;

        if (reservationStatus == PassengerReservationStatus.CONFIRMED) {

            if (activeConfirmedAssignments.size() != 1) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Expected exactly one confirmed seat assignment."
                );
            }

            classType = activeConfirmedAssignments.get(0)
                    .getSeat()
                    .getCoach()
                    .getClassType();

        } else if (!activeConfirmedAssignments.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "RAC/Waiting List passenger unexpectedly has a confirmed seat."
            );
        }

        // Derive departure from the booking's source stop and train-run date.
        RouteStop source = booking.getSourceRouteStop();

        if (source.getDepartureTime() == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Source station departure time is unavailable."
            );
        }

        int dayOffset = source.getDayOffset() == null
                ? 0
                : source.getDayOffset();

        LocalDateTime departureDateTime =
                booking.getTrainRun()
                        .getJourneyDate()
                        .plusDays(dayOffset)
                        .atTime(source.getDepartureTime());

        LocalDateTime now = LocalDateTime.now();

        // Calculate refund before mutating inventory or queue state.
        CancellationQuote quote;

        try {
            quote = policyCalculator.calculate(
                    passenger.getFare(),
                    reservationStatus,
                    booking.getTrainRun().getTrain().getTrainType(),
                    classType,
                    departureDateTime,
                    now
            );
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    ex.getMessage()
            );
        }

        if (quote.requiresTdr()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This cancellation requires separate TDR handling. "
                            + "No booking or inventory changes were made. "
                            + quote.explanation()
            );
        }

        // Find exactly one successful payment. A failed retry must not
        // hide an earlier successful payment.
        List<Payment> successfulPayments =
                paymentRepository.findByBooking_Id(bookingId)
                        .stream()
                        .filter(p -> p.getPaymentStatus()
                                == PaymentStatus.SUCCESS)
                        .toList();

        if (successfulPayments.size() != 1) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Expected exactly one successful payment for this booking."
            );
        }

        Payment successfulPayment = successfulPayments.get(0);

        // Include pending and successful refunds in the amount already
        // committed against this payment. Failed refunds are excluded.
        BigDecimal alreadyCommitted = refundRepository
                .findByPayment_Id(successfulPayment.getId())
                .stream()
                .filter(r -> r.getRefundStatus() == RefundStatus.INITIATED
                        || r.getRefundStatus() == RefundStatus.PROCESSING
                        || r.getRefundStatus() == RefundStatus.SUCCESS)
                .map(Refund::getRefundAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal availableForRefund =
                successfulPayment.getAmount().subtract(alreadyCommitted);

        if (quote.refundAmount().compareTo(availableForRefund) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Calculated refund exceeds the remaining successful payment amount."
            );
        }

        // Remove RAC/WL entry or release the confirmed seat.
        if (reservationStatus == PassengerReservationStatus.RAC
                || reservationStatus == PassengerReservationStatus.WAITING) {

            queueService.removePassengerFromQueue(
                    trainRunId,
                    passenger
            );

        } else {

            SeatAssignment releasedAssignment =
                    activeConfirmedAssignments.get(0);

            releasedAssignment.setStatus(
                    SeatAssignmentStatus.CANCELLED
            );
            releasedAssignment.setExpiresAt(null);

            seatAssignmentRepository.save(releasedAssignment);

            // Promote the first eligible RAC passenger for this segment.
            queueService.promoteAfterSeatRelease(
                    trainRunId,
                    releasedAssignment
            );
        }

        passenger.setReservationStatus(
                PassengerReservationStatus.CANCELLED
        );
        passengerRepository.save(passenger);

        // Persist the cancellation record.
        Cancellation cancellation = new Cancellation();
        cancellation.setBookingPassenger(passenger);
        cancellation.setCancellationReference(
                "CAN-" + UUID.randomUUID()
        );

        String reason = quote.policyCode();

        if (request != null
                && request.getReason() != null
                && !request.getReason().isBlank()) {
            reason += ": " + request.getReason().trim();
        }

        cancellation.setReason(reason);
        cancellation.setRefundAmount(quote.refundAmount());

        cancellation.setStatus(
                quote.refundAmount().compareTo(BigDecimal.ZERO) > 0
                        ? CancellationStatus.INITIATED
                        : CancellationStatus.COMPLETED
        );

        cancellation = cancellationRepository.save(cancellation);

        // Create a refund request only when the calculated amount is > 0.
        Refund refund = null;

        if (quote.refundAmount().compareTo(BigDecimal.ZERO) > 0) {

            refund = new Refund();
            refund.setCancellation(cancellation);
            refund.setPayment(successfulPayment);
            refund.setRefundAmount(quote.refundAmount());
            refund.setRefundStatus(RefundStatus.INITIATED);
            refund.setRefundReference(
                    "RFD-" + UUID.randomUUID()
            );

            refund = refundRepository.save(refund);

            // Create initial refund attempt in the same transaction.
            RefundAttempt attempt = new RefundAttempt();

            attempt.setRefund(refund);
            attempt.setAttemptNumber(1);
            attempt.setIdempotencyKey(UUID.randomUUID().toString());
            attempt.setAttemptStatus(RefundAttemptStatus.INITIATED);
            attempt.setRequestedAt(LocalDateTime.now());

            refundAttemptRepository.save(attempt);
        }

        // Recalculate booking-level status from all its passengers.
        List<BookingPassenger> allPassengers =
                passengerRepository.findByBooking_Id(bookingId);

        boolean allCancelled = allPassengers.stream()
                .allMatch(p -> p.getReservationStatus()
                        == PassengerReservationStatus.CANCELLED);

        boolean atLeastOneCancelled = allPassengers.stream()
                .anyMatch(p -> p.getReservationStatus()
                        == PassengerReservationStatus.CANCELLED);

        if (allCancelled) {
            booking.setBookingStatus(BookingStatus.CANCELLED);
        } else if (atLeastOneCancelled) {
            booking.setBookingStatus(
                    BookingStatus.PARTIALLY_CANCELLED
            );
        }

        bookingRepository.save(booking);

        String message = refund == null
                ? "Passenger cancelled. No refund is due under the calculated policy."
                : "Passenger cancelled. Refund request has been created.";

        return new CancellationResponse(
                booking.getId(),
                booking.getPnr(),
                passenger.getId(),
                passenger.getPassengerName(),
                passenger.getReservationStatus().name(),

                cancellation.getId(),
                cancellation.getCancellationReference(),
                cancellation.getStatus().name(),

                quote.originalFare(),
                quote.cancellationCharge(),
                quote.refundAmount(),

                quote.policyCode(),
                quote.explanation(),
                quote.requiresTdr(),

                refund == null ? null : refund.getId(),
                refund == null ? null : refund.getRefundReference(),
                refund == null ? null : refund.getRefundStatus().name(),

                booking.getBookingStatus().name(),
                message
        );
    }
}
