
package com.railreserve.payment.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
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
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.inventory.repository.SeatAssignmentRepository;
import com.railreserve.payment.dto.PaymentRequest;
import com.railreserve.payment.dto.PaymentResponse;
import com.railreserve.payment.dto.PaymentResultRequest;
import com.railreserve.payment.entity.IdempotencyRecord;
import com.railreserve.payment.entity.Payment;
import com.railreserve.payment.entity.PaymentStatus;
import com.railreserve.payment.gateway.MockPaymentGateway;
import com.railreserve.payment.repository.IdempotencyRecordRepository;
import com.railreserve.payment.repository.PaymentRepository;
import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

import tools.jackson.databind.ObjectMapper;

import com.railreserve.refund.service.RefundRecoveryService;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final SeatAssignmentRepository seatAssignmentRepository;
    private final MockPaymentGateway paymentGateway;
    private final BookingPassengerRepository bookingPassengerRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final RefundRecoveryService refundRecoveryService;
    private final ObjectMapper objectMapper;

    public PaymentService(
            PaymentRepository paymentRepository,
            BookingRepository bookingRepository,
            UserRepository userRepository,
            SeatAssignmentRepository seatAssignmentRepository,
            BookingPassengerRepository bookingPassengerRepository,
            MockPaymentGateway paymentGateway,
            IdempotencyRecordRepository idempotencyRecordRepository,
            ObjectMapper objectMapper,
            RefundRecoveryService refundRecoveryService) {

        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.userRepository = userRepository;
        this.seatAssignmentRepository = seatAssignmentRepository;
        this.bookingPassengerRepository = bookingPassengerRepository;
        this.paymentGateway = paymentGateway;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.objectMapper = objectMapper;
        this.refundRecoveryService = refundRecoveryService;
    }

    @Transactional
    public PaymentResponse initiatePayment(
            PaymentRequest request,
            Authentication authentication,
            String idempotencyKey) {

        // 1. Validate the idempotency key.
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Idempotency-Key must not be blank."
            );
        }

        idempotencyKey = idempotencyKey.trim();

        if (idempotencyKey.length() > 100) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Idempotency-Key must not exceed 100 characters."
            );
        }

        // 2. Identify the authenticated user.
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Authenticated user not found."
                ));

        // 3. Lock the booking to prevent concurrent payment initiation.
        Booking booking = bookingRepository.findByIdForUpdate(
                request.getBookingId()
        ).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Booking not found."
        ));

        // 4. Verify booking ownership.
        if (!booking.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot initiate payment for another user's booking."
            );
        }

        // 5. Generate a deterministic request hash.
        String operationType = "PAYMENT_INITIATE";

        String requestHash = generateRequestHash(
                request.getBookingId(),
                request.getPaymentMethod().name()
        );

        // 6. Atomically claim the idempotency key.
        idempotencyRecordRepository.insertIfAbsent(
                user.getId(),
                idempotencyKey,
                operationType,
                requestHash,
                LocalDateTime.now().plusHours(24)
        );

        // 7. Retrieve the existing or newly created record.
        IdempotencyRecord record =
                idempotencyRecordRepository.findRecord(
                        user.getId(),
                        operationType,
                        idempotencyKey
                ).orElseThrow(() -> new IllegalStateException(
                        "Unable to retrieve idempotency record."
                ));

        // 8. Reject the same key if the request is different.
        if (!requestHash.equals(record.getRequestHash())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Idempotency key was already used for a different request."
            );
        }

        // 9. Replay the original response for completed requests.
        if ("COMPLETED".equals(record.getStatus())) {

            if (record.getResponsePayload() == null) {
                throw new IllegalStateException(
                        "Completed idempotency record has no stored response."
                );
            }

            return objectMapper.readValue(
                    record.getResponsePayload(),
                    PaymentResponse.class
            );
        }

        // 10. Reject records that cannot be processed.
        if (!"IN_PROGRESS".equals(record.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This idempotency key cannot be reused."
            );
        }

        // 11. Only pending bookings can receive a new payment.
        if (booking.getBookingStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Booking is not awaiting payment."
            );
        }

        // 12. Verify that every passenger has an active seat hold.
        LocalDateTime now = LocalDateTime.now();

        long passengerCount =
                bookingPassengerRepository.countByBooking_Id(
                        booking.getId()
                );

        long activeHoldCount =
                seatAssignmentRepository.countActiveHoldsForBooking(
                        booking.getId(),
                        SeatAssignmentStatus.HELD,
                        now
                );

        long passengersWithActiveHolds =
                seatAssignmentRepository.countPassengersWithActiveHolds(
                        booking.getId(),
                        SeatAssignmentStatus.HELD,
                        now
                );

        if (passengerCount == 0
                || activeHoldCount != passengerCount
                || passengersWithActiveHolds != passengerCount) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "One or more seat holds have expired or are unavailable."
            );
        }

        // 13. Check whether an active payment attempt already exists.
        Payment existingPayment =
                paymentRepository
                        .findTopByBooking_IdOrderByCreatedAtDesc(
                                booking.getId()
                        )
                        .orElse(null);

        if (existingPayment != null
                && (existingPayment.getPaymentStatus() == PaymentStatus.INITIATED
                || existingPayment.getPaymentStatus() == PaymentStatus.PROCESSING)) {

            PaymentResponse response = toResponse(
                    existingPayment,
                    "An active payment attempt already exists."
            );

            completeIdempotencyRecord(record, response);

            return response;
        }

        // 14. Create a new payment using the database fare.
        Payment payment = new Payment();

        payment.setBooking(booking);
        payment.setAmount(booking.getTotalFare());
        payment.setCurrency(booking.getCurrency());
        payment.setPaymentMethod(request.getPaymentMethod());
        payment.setPaymentStatus(PaymentStatus.INITIATED);

        String providerKey = UUID.randomUUID().toString();

        payment.setProviderIdempotencyKey(providerKey);

        // Save first to generate the payment ID.
        payment = paymentRepository.saveAndFlush(payment);

        // 15. Create the simulated gateway payment intent.
        String transactionReference =
                paymentGateway.createPaymentIntent(
                        payment.getId(),
                        payment.getAmount(),
                        payment.getCurrency(),
                        payment.getPaymentMethod(),
                        providerKey
                );

        payment.setTransactionReference(transactionReference);

        payment = paymentRepository.save(payment);

        // 16. Build and persist the response for future retries.
        PaymentResponse response = toResponse(
                payment,
                "Payment initiated. Complete the mock payment process."
        );

        completeIdempotencyRecord(record, response);

        return response;
    }

    @Transactional
    public PaymentResponse processMockPaymentResult(
            Long paymentId,
            PaymentResultRequest request,
            Authentication authentication) {

        // 1. Identify the authenticated user.
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Authenticated user not found."
                ));

        // 2. Read the payment to identify its booking.
        Payment initialPayment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Payment not found."
                ));

        Long bookingId = initialPayment.getBooking().getId();

        // 3. Lock the booking first.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Booking not found."
                ));

        // 4. Verify ownership.
        if (!booking.getUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You cannot process payment for another user's booking."
            );
        }

        // 5. Lock the payment after locking the booking.
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Payment not found."
                ));

        // 6. Ensure the payment still belongs to the same booking.
        if (!payment.getBooking().getId().equals(booking.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment-booking relationship changed."
            );
        }

        // 7. Verify the transaction reference.
        if (payment.getTransactionReference() == null
                || !payment.getTransactionReference()
                        .equals(request.getTransactionReference())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Invalid transaction reference."
            );
        }

        boolean successful = request.getSuccess();
        LocalDateTime now = LocalDateTime.now();

        // 8. Handle repeated callbacks safely.
        if (payment.getPaymentStatus() == PaymentStatus.SUCCESS
                || payment.getPaymentStatus() == PaymentStatus.FAILED) {

            boolean sameResult =
                    (successful
                            && payment.getPaymentStatus() == PaymentStatus.SUCCESS)
                    || (!successful
                            && payment.getPaymentStatus() == PaymentStatus.FAILED);

            if (!sameResult) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Payment already has a different final result."
                );
            }

            return toResponse(
                    payment,
                    "Payment result was already processed."
            );
        }

        // 9. Only initiated or processing payments can receive a result.
        if (payment.getPaymentStatus() != PaymentStatus.INITIATED
                && payment.getPaymentStatus() != PaymentStatus.PROCESSING) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment cannot receive a result in its current state."
            );
        }

        // 10. A result can only be processed for a pending booking.
        if (booking.getBookingStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Booking is not awaiting payment."
            );
        }

        // 11. Lock currently valid seat holds.
        List<SeatAssignment> activeHolds =
                seatAssignmentRepository.findActiveHoldsForBookingForUpdate(
                        booking.getId(),
                        SeatAssignmentStatus.HELD,
                        now
                );

        long passengerCount =
                bookingPassengerRepository.countByBooking_Id(booking.getId());

        Set<Long> passengerIds = new HashSet<>();

        for (SeatAssignment assignment : activeHolds) {
            passengerIds.add(
                    assignment.getBookingPassenger().getId()
            );
        }

        boolean allHoldsValid =
                passengerCount > 0
                && activeHolds.size() == passengerCount
                && passengerIds.size() == passengerCount;

        // 12. Process successful payment.
        if (successful) {

            // Money was received, but the seats are no longer available.
        	if (!allHoldsValid) {

        	    // Payment succeeded, but the seat holds expired.
        	    payment.setPaymentStatus(PaymentStatus.SUCCESS);
        	    payment.setCompletedAt(now);

        	    booking.setBookingStatus(BookingStatus.EXPIRED);

        	    paymentRepository.save(payment);

        	    // Create cancellation and refund records for every passenger.
        	    refundRecoveryService.createExpiredHoldRefunds(
        	            booking,
        	            payment
        	    );

        	    return toResponse(
        	            payment,
        	            "Payment succeeded, but the seat holds expired. "
        	            + "Booking was not confirmed. Refund requests have been created."
        	    );
        	}

            // Confirm every active seat hold.
            for (SeatAssignment assignment : activeHolds) {

                assignment.setStatus(SeatAssignmentStatus.CONFIRMED);
                assignment.setExpiresAt(null);

                BookingPassenger passenger =
                        assignment.getBookingPassenger();

                passenger.setReservationStatus(
                        PassengerReservationStatus.CONFIRMED
                );
            }

            payment.setPaymentStatus(PaymentStatus.SUCCESS);
            payment.setCompletedAt(now);

            booking.setBookingStatus(BookingStatus.CONFIRMED);

            seatAssignmentRepository.saveAll(activeHolds);
            paymentRepository.save(payment);

            return toResponse(
                    payment,
                    "Payment successful. Booking confirmed."
            );
        }

        // 13. Process failed payment.
        payment.setPaymentStatus(PaymentStatus.FAILED);
        payment.setCompletedAt(now);

        // Keep the booking pending if its holds are still valid.
        // This allows another payment attempt.
        if (!allHoldsValid) {
            booking.setBookingStatus(BookingStatus.EXPIRED);
        }

        paymentRepository.save(payment);

        return toResponse(
                payment,
                allHoldsValid
                        ? "Payment failed. You may retry while your seat holds remain active."
                        : "Payment failed and seat holds have expired. Booking expired."
        );
    }

    // Generates a deterministic SHA-256 hash for the request.
    private String generateRequestHash(
            Long bookingId,
            String paymentMethod) {

        try {
            String canonicalRequest = bookingId + "|" + paymentMethod;

            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    canonicalRequest.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 algorithm is unavailable.",
                    exception
            );
        }
    }

    // Stores the original response against the idempotency key.
    private void completeIdempotencyRecord(
            IdempotencyRecord record,
            PaymentResponse response) {

        record.setStatus("COMPLETED");
        record.setBookingId(response.getBookingId());
        record.setPaymentId(response.getPaymentId());
        record.setResponseCode(201);

        record.setResponsePayload(
                objectMapper.writeValueAsString(response)
        );

        idempotencyRecordRepository.save(record);
    }

    // Converts Payment entity into PaymentResponse DTO.
    private PaymentResponse toResponse(
            Payment payment,
            String message) {

        return new PaymentResponse(
                payment.getId(),
                payment.getBooking().getId(),
                payment.getBooking().getPnr(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getPaymentMethod().name(),
                payment.getPaymentStatus().name(),
                payment.getTransactionReference(),
                message
        );
    }
}
