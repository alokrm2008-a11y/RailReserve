
package com.railreserve.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.railreserve.refund.service.RefundRecoveryService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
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
import com.railreserve.payment.entity.PaymentMethod;
import com.railreserve.payment.entity.PaymentStatus;
import com.railreserve.payment.gateway.MockPaymentGateway;
import com.railreserve.payment.repository.IdempotencyRecordRepository;
import com.railreserve.payment.repository.PaymentRepository;
import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

import tools.jackson.databind.ObjectMapper;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SeatAssignmentRepository seatAssignmentRepository;

    @Mock
    private BookingPassengerRepository bookingPassengerRepository;

    @Mock
    private MockPaymentGateway paymentGateway;

    @Mock
    private IdempotencyRecordRepository idempotencyRecordRepository;
    
    @Mock
    private RefundRecoveryService refundRecoveryService;

    @Mock
    private Authentication authentication;

    @Mock
    private User user;

    @Mock
    private User bookingOwner;

    @Mock
    private Booking booking;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private PaymentService paymentService;

    private PaymentRequest request;

    private IdempotencyRecord idempotencyRecord;

    private static final String IDEMPOTENCY_KEY = "test-key";

    @BeforeEach
    void setUp() {

        // Prepare payment request.
        request = new PaymentRequest();
        request.setBookingId(10L);
        request.setPaymentMethod(PaymentMethod.MOCK);

        // Prepare idempotency record.
        idempotencyRecord = new IdempotencyRecord();
        idempotencyRecord.setUserId(1L);
        idempotencyRecord.setIdempotencyKey(IDEMPOTENCY_KEY);
        idempotencyRecord.setOperationType("PAYMENT_INITIATE");
        idempotencyRecord.setStatus("IN_PROGRESS");

        // Authentication.
        when(authentication.getName())
                .thenReturn("test@example.com");

        // User.
        when(userRepository.findByEmail("test@example.com"))
                .thenReturn(Optional.of(user));

        when(user.getId()).thenReturn(1L);

        // Booking.
        when(bookingRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(booking));

        when(booking.getId()).thenReturn(10L);
        when(booking.getUser()).thenReturn(bookingOwner);
        when(bookingOwner.getId()).thenReturn(1L);

        when(booking.getBookingStatus())
                .thenReturn(BookingStatus.PENDING_PAYMENT);

        when(booking.getTotalFare())
                .thenReturn(new BigDecimal("500.00"));

        when(booking.getCurrency()).thenReturn("INR");
        when(booking.getPnr()).thenReturn("RRTEST000010");

        // Two passengers must have two active seat holds.
        when(bookingPassengerRepository.countByBooking_Id(10L))
                .thenReturn(2L);

        when(seatAssignmentRepository.countActiveHoldsForBooking(
                eq(10L),
                eq(SeatAssignmentStatus.HELD),
                any(LocalDateTime.class)
        )).thenReturn(2L);

        when(seatAssignmentRepository.countPassengersWithActiveHolds(
                eq(10L),
                eq(SeatAssignmentStatus.HELD),
                any(LocalDateTime.class)
        )).thenReturn(2L);

        // No previous payment attempt.
        when(paymentRepository.findTopByBooking_IdOrderByCreatedAtDesc(10L))
                .thenReturn(Optional.empty());

        // Simulate atomic idempotency-key insertion.
        // Do not overwrite a hash that represents an earlier request.
        doAnswer(invocation -> {

            String requestHash = invocation.getArgument(3);

            if (idempotencyRecord.getRequestHash() == null) {
                idempotencyRecord.setRequestHash(requestHash);
            }

            return 1;

        }).when(idempotencyRecordRepository).insertIfAbsent(
                eq(1L),
                eq(IDEMPOTENCY_KEY),
                eq("PAYMENT_INITIATE"),
                anyString(),
                any(LocalDateTime.class)
        );

        // Return the idempotency record.
        when(idempotencyRecordRepository.findRecord(
                1L,
                "PAYMENT_INITIATE",
                IDEMPOTENCY_KEY
        )).thenAnswer(invocation ->
                Optional.of(idempotencyRecord)
        );
    }

    // Helper to generate the same hash as PaymentService.
    private String generateTestHash(String canonicalRequest) throws Exception {

        MessageDigest digest = MessageDigest.getInstance("SHA-256");

        byte[] hash = digest.digest(
                canonicalRequest.getBytes(StandardCharsets.UTF_8)
        );

        return HexFormat.of().formatHex(hash);
    }

    // ---------------------------------------------------------
    // TEST 1: Successful payment initiation
    // ---------------------------------------------------------

    @Test
    void initiatePaymentSuccessfully() {

        when(paymentRepository.saveAndFlush(any(Payment.class)))
                .thenAnswer(invocation -> {

                    Payment payment = invocation.getArgument(0);

                    ReflectionTestUtils.setField(
                            payment,
                            "id",
                            101L
                    );

                    return payment;
                });

        when(paymentRepository.save(any(Payment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(paymentGateway.createPaymentIntent(
                eq(101L),
                eq(new BigDecimal("500.00")),
                eq("INR"),
                eq(PaymentMethod.MOCK),
                anyString()
        )).thenReturn("MOCK-TXN-101");

        PaymentResponse response =
                paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                );

        assertNotNull(response);
        assertEquals(101L, response.getPaymentId());
        assertEquals(10L, response.getBookingId());
        assertEquals("RRTEST000010", response.getPnr());
        assertEquals(new BigDecimal("500.00"), response.getAmount());
        assertEquals("INR", response.getCurrency());
        assertEquals("MOCK", response.getPaymentMethod());
        assertEquals("INITIATED", response.getPaymentStatus());
        assertEquals("MOCK-TXN-101", response.getTransactionReference());

        assertEquals("COMPLETED", idempotencyRecord.getStatus());
        assertEquals(101L, idempotencyRecord.getPaymentId());
        assertEquals(10L, idempotencyRecord.getBookingId());
        assertNotNull(idempotencyRecord.getResponsePayload());

        verify(paymentRepository).saveAndFlush(any(Payment.class));

        verify(paymentGateway).createPaymentIntent(
                eq(101L),
                eq(new BigDecimal("500.00")),
                eq("INR"),
                eq(PaymentMethod.MOCK),
                anyString()
        );

        verify(idempotencyRecordRepository).save(idempotencyRecord);
    }

    // ---------------------------------------------------------
    // TEST 2: Reject another user's booking
    // ---------------------------------------------------------

    @Test
    void shouldRejectPaymentForAnotherUsersBooking() {

        when(bookingOwner.getId()).thenReturn(2L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                )
        );

        assertEquals(
                HttpStatus.FORBIDDEN,
                exception.getStatusCode()
        );

        verify(paymentRepository, never())
                .saveAndFlush(any(Payment.class));

        verify(paymentGateway, never())
                .createPaymentIntent(
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );

        verify(idempotencyRecordRepository, never())
                .insertIfAbsent(
                        anyLong(),
                        anyString(),
                        anyString(),
                        anyString(),
                        any(LocalDateTime.class)
                );
    }

    // ---------------------------------------------------------
    // TEST 3: Reject booking that is not pending payment
    // ---------------------------------------------------------

    @Test
    void shouldRejectPaymentWhenBookingIsNotPending() {

        when(booking.getBookingStatus())
                .thenReturn(BookingStatus.CONFIRMED);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(paymentRepository, never())
                .saveAndFlush(any(Payment.class));
    }

    // ---------------------------------------------------------
    // TEST 4: Reject payment when passenger has no active hold
    // ---------------------------------------------------------

    @Test
    void shouldRejectPaymentWhenPassengerHasNoActiveHold() {

        when(seatAssignmentRepository.countActiveHoldsForBooking(
                eq(10L),
                eq(SeatAssignmentStatus.HELD),
                any(LocalDateTime.class)
        )).thenReturn(1L);

        when(seatAssignmentRepository.countPassengersWithActiveHolds(
                eq(10L),
                eq(SeatAssignmentStatus.HELD),
                any(LocalDateTime.class)
        )).thenReturn(1L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(paymentRepository, never())
                .saveAndFlush(any(Payment.class));
    }

    // ---------------------------------------------------------
    // TEST 5: Reject payment when no passengers exist
    // ---------------------------------------------------------

    @Test
    void shouldRejectPaymentWhenNoPassengersExist() {

        when(bookingPassengerRepository.countByBooking_Id(10L))
                .thenReturn(0L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(paymentRepository, never())
                .saveAndFlush(any(Payment.class));
    }

    // ---------------------------------------------------------
    // TEST 6: Return existing active payment
    // ---------------------------------------------------------

    @Test
    void shouldReturnExistingActivePayment() {

        Payment existingPayment = mock(Payment.class);

        when(paymentRepository.findTopByBooking_IdOrderByCreatedAtDesc(10L))
                .thenReturn(Optional.of(existingPayment));

        when(existingPayment.getId()).thenReturn(200L);
        when(existingPayment.getBooking()).thenReturn(booking);
        when(existingPayment.getAmount()).thenReturn(new BigDecimal("500.00"));
        when(existingPayment.getCurrency()).thenReturn("INR");
        when(existingPayment.getPaymentMethod()).thenReturn(PaymentMethod.MOCK);
        when(existingPayment.getPaymentStatus()).thenReturn(PaymentStatus.INITIATED);
        when(existingPayment.getTransactionReference()).thenReturn("MOCK-TXN-200");

        PaymentResponse response =
                paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                );

        assertNotNull(response);
        assertEquals(200L, response.getPaymentId());
        assertEquals("INITIATED", response.getPaymentStatus());
        assertEquals("MOCK-TXN-200", response.getTransactionReference());

        assertEquals(
                "An active payment attempt already exists.",
                response.getMessage()
        );

        assertEquals("COMPLETED", idempotencyRecord.getStatus());
        assertNotNull(idempotencyRecord.getResponsePayload());

        verify(paymentRepository, never())
                .saveAndFlush(any(Payment.class));

        verify(paymentGateway, never())
                .createPaymentIntent(
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );

        verify(idempotencyRecordRepository).save(idempotencyRecord);
    }

    // ---------------------------------------------------------
    // TEST 7: Allow new payment after previous attempt failed
    // ---------------------------------------------------------

    @Test
    void shouldAllowNewPaymentAfterPreviousAttemptFailed() {

        Payment failedPayment = mock(Payment.class);

        when(paymentRepository.findTopByBooking_IdOrderByCreatedAtDesc(10L))
                .thenReturn(Optional.of(failedPayment));

        when(failedPayment.getPaymentStatus())
                .thenReturn(PaymentStatus.FAILED);

        when(paymentRepository.saveAndFlush(any(Payment.class)))
                .thenAnswer(invocation -> {

                    Payment payment = invocation.getArgument(0);

                    ReflectionTestUtils.setField(
                            payment,
                            "id",
                            102L
                    );

                    return payment;
                });

        when(paymentRepository.save(any(Payment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(paymentGateway.createPaymentIntent(
                eq(102L),
                eq(new BigDecimal("500.00")),
                eq("INR"),
                eq(PaymentMethod.MOCK),
                anyString()
        )).thenReturn("MOCK-TXN-102");

        PaymentResponse response =
                paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                );

        assertNotNull(response);
        assertEquals(102L, response.getPaymentId());
        assertEquals("INITIATED", response.getPaymentStatus());
        assertEquals("MOCK-TXN-102", response.getTransactionReference());

        assertEquals("COMPLETED", idempotencyRecord.getStatus());

        verify(paymentRepository).saveAndFlush(any(Payment.class));

        verify(paymentGateway).createPaymentIntent(
                eq(102L),
                eq(new BigDecimal("500.00")),
                eq("INR"),
                eq(PaymentMethod.MOCK),
                anyString()
        );
    }

    // ---------------------------------------------------------
    // TEST 8: Reject reuse of key with a different request
    // ---------------------------------------------------------

    @Test
    void shouldRejectSameIdempotencyKeyWithDifferentRequest() throws Exception {

        // Store the hash of the original request: booking 10.
        idempotencyRecord.setRequestHash(
                generateTestHash("10|MOCK")
        );

        // Change the booking ID while keeping the same key.
        request.setBookingId(11L);

        when(bookingRepository.findByIdForUpdate(11L))
                .thenReturn(Optional.of(booking));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertTrue(
                exception.getReason().contains(
                        "already used for a different request"
                )
        );

        verify(paymentRepository, never())
                .saveAndFlush(any(Payment.class));

        verify(paymentGateway, never())
                .createPaymentIntent(
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );
    }

    // ---------------------------------------------------------
    // TEST 9: Replay response for completed idempotency key
    // ---------------------------------------------------------

    @Test
    void shouldReplayOriginalResponseForCompletedIdempotencyKey()
            throws Exception {

        String requestHash = generateTestHash("10|MOCK");

        idempotencyRecord.setRequestHash(requestHash);
        idempotencyRecord.setStatus("COMPLETED");

        PaymentResponse originalResponse = new PaymentResponse(
                101L,
                10L,
                "RRTEST000010",
                new BigDecimal("500.00"),
                "INR",
                "MOCK",
                "INITIATED",
                "MOCK-TXN-101",
                "Payment initiated. Complete the mock payment process."
        );

        idempotencyRecord.setResponsePayload(
                objectMapper.writeValueAsString(originalResponse)
        );

        PaymentResponse response =
                paymentService.initiatePayment(
                        request,
                        authentication,
                        IDEMPOTENCY_KEY
                );

        assertNotNull(response);
        assertEquals(101L, response.getPaymentId());
        assertEquals(10L, response.getBookingId());
        assertEquals("MOCK-TXN-101", response.getTransactionReference());

        // A replay must not create another payment.
        verify(paymentRepository, never())
                .saveAndFlush(any(Payment.class));

        verify(paymentGateway, never())
                .createPaymentIntent(
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );
    }
    
    private PaymentResultRequest createPaymentResult(boolean success) {

        PaymentResultRequest request = new PaymentResultRequest();

        request.setSuccess(success);
        request.setTransactionReference("MOCK-TXN-101");

        return request;
    }
    
    private Payment preparePaymentForCallback(
            PaymentStatus initialStatus) {

        Payment payment = mock(Payment.class);

        AtomicReference<PaymentStatus> status =
                new AtomicReference<>(initialStatus);

        when(paymentRepository.findById(101L))
                .thenReturn(Optional.of(payment));

        when(paymentRepository.findByIdForUpdate(101L))
                .thenReturn(Optional.of(payment));

        when(payment.getBooking()).thenReturn(booking);
        when(payment.getId()).thenReturn(101L);

        when(payment.getTransactionReference())
                .thenReturn("MOCK-TXN-101");

        when(payment.getPaymentStatus())
                .thenAnswer(invocation -> status.get());

        doAnswer(invocation -> {
            status.set(invocation.getArgument(0));
            return null;
        }).when(payment).setPaymentStatus(any(PaymentStatus.class));

        when(payment.getAmount())
                .thenReturn(new BigDecimal("500.00"));

        when(payment.getCurrency()).thenReturn("INR");
        when(payment.getPaymentMethod()).thenReturn(PaymentMethod.MOCK);

        return payment;
    }
    
 // ---------------------------------------------------------
 // TEST 10: Successful payment confirms booking and seats
 // ---------------------------------------------------------

 @Test
 void shouldConfirmBookingAndSeatsAfterSuccessfulPayment() {

     Payment payment = preparePaymentForCallback(
             PaymentStatus.INITIATED
     );

     BookingPassenger passenger1 = mock(BookingPassenger.class);
     BookingPassenger passenger2 = mock(BookingPassenger.class);

     when(passenger1.getId()).thenReturn(1L);
     when(passenger2.getId()).thenReturn(2L);

     SeatAssignment hold1 = mock(SeatAssignment.class);
     SeatAssignment hold2 = mock(SeatAssignment.class);

     when(hold1.getBookingPassenger()).thenReturn(passenger1);
     when(hold2.getBookingPassenger()).thenReturn(passenger2);

     when(seatAssignmentRepository.findActiveHoldsForBookingForUpdate(
             eq(10L),
             eq(SeatAssignmentStatus.HELD),
             any(LocalDateTime.class)
     )).thenReturn(List.of(hold1, hold2));

     when(bookingPassengerRepository.countByBooking_Id(10L))
             .thenReturn(2L);

     PaymentResponse response =
             paymentService.processMockPaymentResult(
                     101L,
                     createPaymentResult(true),
                     authentication
             );

     assertEquals("SUCCESS", response.getPaymentStatus());
     assertEquals(
    	        "Payment successful. Booking confirmed.",
    	        response.getMessage()
    	);

     verify(payment).setPaymentStatus(PaymentStatus.SUCCESS);
     verify(payment).setCompletedAt(any(LocalDateTime.class));

     verify(booking).setBookingStatus(BookingStatus.CONFIRMED);

     verify(hold1).setStatus(SeatAssignmentStatus.CONFIRMED);
     verify(hold2).setStatus(SeatAssignmentStatus.CONFIRMED);

     verify(hold1).setExpiresAt(null);
     verify(hold2).setExpiresAt(null);

     verify(passenger1).setReservationStatus(
             PassengerReservationStatus.CONFIRMED
     );

     verify(passenger2).setReservationStatus(
             PassengerReservationStatus.CONFIRMED
     );

     verify(seatAssignmentRepository).saveAll(
             List.of(hold1, hold2)
     );
 }


 // ---------------------------------------------------------
 // TEST 11: Failed payment preserves active holds
 // ---------------------------------------------------------

 @Test
 void shouldKeepBookingPendingWhenPaymentFails() {

     Payment payment = preparePaymentForCallback(
             PaymentStatus.INITIATED
     );

     BookingPassenger passenger1 = mock(BookingPassenger.class);
     BookingPassenger passenger2 = mock(BookingPassenger.class);

     when(passenger1.getId()).thenReturn(1L);
     when(passenger2.getId()).thenReturn(2L);

     SeatAssignment hold1 = mock(SeatAssignment.class);
     SeatAssignment hold2 = mock(SeatAssignment.class);

     when(hold1.getBookingPassenger()).thenReturn(passenger1);
     when(hold2.getBookingPassenger()).thenReturn(passenger2);

     when(seatAssignmentRepository.findActiveHoldsForBookingForUpdate(
             eq(10L),
             eq(SeatAssignmentStatus.HELD),
             any(LocalDateTime.class)
     )).thenReturn(List.of(hold1, hold2));

     when(bookingPassengerRepository.countByBooking_Id(10L))
             .thenReturn(2L);

     PaymentResponse response =
             paymentService.processMockPaymentResult(
                     101L,
                     createPaymentResult(false),
                     authentication
             );

     assertEquals("FAILED", response.getPaymentStatus());

     verify(payment).setPaymentStatus(PaymentStatus.FAILED);
     verify(payment).setCompletedAt(any(LocalDateTime.class));

     verify(booking, never()).setBookingStatus(any());

     verify(hold1, never()).setStatus(any());
     verify(hold2, never()).setStatus(any());

     verify(bookingPassengerRepository)
             .countByBooking_Id(10L);
 }


 // ---------------------------------------------------------
 // TEST 12: Late success does not confirm expired seats
 // ---------------------------------------------------------

 @Test
 void shouldNotConfirmBookingWhenPaymentSucceedsAfterHoldsExpire() {

     Payment payment = preparePaymentForCallback(
             PaymentStatus.INITIATED
     );

     when(seatAssignmentRepository.findActiveHoldsForBookingForUpdate(
             eq(10L),
             eq(SeatAssignmentStatus.HELD),
             any(LocalDateTime.class)
     )).thenReturn(List.of());

     when(bookingPassengerRepository.countByBooking_Id(10L))
             .thenReturn(2L);

     PaymentResponse response =
             paymentService.processMockPaymentResult(
                     101L,
                     createPaymentResult(true),
                     authentication
             );

     assertNotNull(response);

     assertEquals("SUCCESS", response.getPaymentStatus());

     assertEquals(
             "Payment succeeded, but the seat holds expired. "
             + "Booking was not confirmed. Refund requests have been created.",
             response.getMessage()
     );

     verify(payment).setPaymentStatus(PaymentStatus.SUCCESS);

     verify(payment).setCompletedAt(any(LocalDateTime.class));

     verify(booking).setBookingStatus(BookingStatus.EXPIRED);

     verify(seatAssignmentRepository, never()).saveAll(any());

     verify(refundRecoveryService).createExpiredHoldRefunds(
             booking,
             payment
     );
 }


 // ---------------------------------------------------------
 // TEST 13: Duplicate successful callback is idempotent
 // ---------------------------------------------------------

 @Test
 void shouldIgnoreDuplicateSuccessfulCallback() {

     Payment payment = preparePaymentForCallback(
             PaymentStatus.SUCCESS
     );

     PaymentResponse response =
             paymentService.processMockPaymentResult(
                     101L,
                     createPaymentResult(true),
                     authentication
             );

     assertEquals("SUCCESS", response.getPaymentStatus());

     assertEquals(
             "Payment result was already processed.",
             response.getMessage()
     );

     verify(seatAssignmentRepository, never())
             .findActiveHoldsForBookingForUpdate(
                     anyLong(),
                     any(),
                     any(LocalDateTime.class)
             );

     verify(payment, never()).setPaymentStatus(any());
     verify(booking, never()).setBookingStatus(any());
 }


 // ---------------------------------------------------------
 // TEST 14: Conflicting callback is rejected
 // ---------------------------------------------------------

 @Test
 void shouldRejectConflictingPaymentCallback() {

     preparePaymentForCallback(PaymentStatus.FAILED);

     ResponseStatusException exception = assertThrows(
             ResponseStatusException.class,
             () -> paymentService.processMockPaymentResult(
                     101L,
                     createPaymentResult(true),
                     authentication
             )
     );

     assertEquals(
             HttpStatus.CONFLICT,
             exception.getStatusCode()
     );

     assertEquals(
             "Payment already has a different final result.",
             exception.getReason()
     );

     verify(seatAssignmentRepository, never())
             .findActiveHoldsForBookingForUpdate(
                     anyLong(),
                     any(),
                     any(LocalDateTime.class)
             );
 }


 // ---------------------------------------------------------
 // TEST 15: Reject callback from another booking owner
 // ---------------------------------------------------------

 @Test
 void shouldRejectPaymentCallbackForAnotherUsersBooking() {

     preparePaymentForCallback(PaymentStatus.INITIATED);

     when(bookingOwner.getId()).thenReturn(2L);

     ResponseStatusException exception = assertThrows(
             ResponseStatusException.class,
             () -> paymentService.processMockPaymentResult(
                     101L,
                     createPaymentResult(true),
                     authentication
             )
     );

     assertEquals(
             HttpStatus.FORBIDDEN,
             exception.getStatusCode()
     );

     verify(paymentRepository, never())
             .findByIdForUpdate(101L);

     verify(seatAssignmentRepository, never())
             .findActiveHoldsForBookingForUpdate(
                     anyLong(),
                     any(),
                     any(LocalDateTime.class)
             );
 }
}
