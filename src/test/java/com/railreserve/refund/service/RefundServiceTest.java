package com.railreserve.refund.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.repository.BookingRepository;
import com.railreserve.cancellation.entity.Cancellation;
import com.railreserve.cancellation.entity.CancellationStatus;
import com.railreserve.cancellation.repository.CancellationRepository;
import com.railreserve.payment.entity.Payment;
import com.railreserve.payment.entity.PaymentStatus;
import com.railreserve.refund.dto.RefundResponse;
import com.railreserve.refund.dto.RefundResultRequest;
import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.entity.RefundAttemptStatus;
import com.railreserve.refund.entity.RefundStatus;
import com.railreserve.refund.repository.RefundRepository;
import com.railreserve.refund.repository.RefundAttemptRepository;
import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RefundServiceTest {

    @Mock
    private RefundRepository refundRepository;

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private CancellationRepository cancellationRepository;

    @Mock
    private RefundAttemptRepository refundAttemptRepository;

    @Mock
    private Authentication authentication;

    @Mock
    private User user;

    @Mock
    private User bookingOwner;

    @Mock
    private Booking booking;

    @Mock
    private BookingPassenger passenger;

    @Mock
    private Payment payment;

    @InjectMocks
    private RefundService refundService;

    private Refund refund;
    private RefundAttempt attempt;
    private Cancellation cancellation;

    private static final Long REFUND_ID = 101L;
    private static final Long ATTEMPT_ID = 401L;
    private static final Long BOOKING_ID = 10L;
    private static final Long CANCELLATION_ID = 201L;
    private static final Long PAYMENT_ID = 301L;

    private static final String EMAIL = "test@example.com";
    private static final String REFUND_REFERENCE = "RFD-TEST-101";

    @BeforeEach
    void setUp() {

        // Authentication
        when(authentication.getName()).thenReturn(EMAIL);

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.of(user));

        when(user.getId()).thenReturn(1L);

        // Booking owner
        when(booking.getId()).thenReturn(BOOKING_ID);
        when(booking.getUser()).thenReturn(bookingOwner);
        when(bookingOwner.getId()).thenReturn(1L);

        when(bookingRepository.findByIdForUpdate(BOOKING_ID))
                .thenReturn(Optional.of(booking));

        // Passenger -> Booking
        when(passenger.getBooking()).thenReturn(booking);

        // Cancellation
        cancellation = new Cancellation();

        ReflectionTestUtils.setField(
                cancellation,
                "id",
                CANCELLATION_ID
        );

        cancellation.setBookingPassenger(passenger);
        cancellation.setCancellationReference("CAN-TEST-201");
        cancellation.setRefundAmount(new BigDecimal("500.00"));
        cancellation.setStatus(CancellationStatus.INITIATED);

        // Payment
        when(payment.getId()).thenReturn(PAYMENT_ID);
        when(payment.getPaymentStatus())
                .thenReturn(PaymentStatus.SUCCESS);

        // Refund
        refund = new Refund();

        ReflectionTestUtils.setField(
                refund,
                "id",
                REFUND_ID
        );

        refund.setCancellation(cancellation);
        refund.setPayment(payment);
        refund.setRefundAmount(new BigDecimal("500.00"));
        refund.setRefundReference(REFUND_REFERENCE);
        refund.setRefundStatus(RefundStatus.INITIATED);

        when(refundRepository.findById(REFUND_ID))
                .thenReturn(Optional.of(refund));

        when(refundRepository.findByIdForUpdate(REFUND_ID))
                .thenReturn(Optional.of(refund));

        // Refund attempt
        attempt = new RefundAttempt();

        ReflectionTestUtils.setField(
                attempt,
                "id",
                ATTEMPT_ID
        );

        attempt.setRefund(refund);
        attempt.setAttemptNumber(1);
        attempt.setIdempotencyKey("IDEMPOTENCY-TEST-401");
        attempt.setAttemptStatus(RefundAttemptStatus.INITIATED);
        attempt.setRequestedAt(
                java.time.LocalDateTime.now()
        );

        when(refundAttemptRepository.findByIdForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt));

        when(refundAttemptRepository.findByRefundIdForUpdate(REFUND_ID))
                .thenReturn(List.of(attempt));
    }

    private RefundResultRequest createRequest(boolean success) {

        RefundResultRequest request = new RefundResultRequest();

        request.setSuccess(success);
        request.setRefundReference(REFUND_REFERENCE);

        return request;
    }

    // TEST 1: Successful refund

    @Test
    void shouldCompleteRefundSuccessfully() {

        RefundResponse response =
                refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                );

        assertNotNull(response);

        assertEquals(REFUND_ID, response.getRefundId());
        assertEquals(CANCELLATION_ID, response.getCancellationId());
        assertEquals(PAYMENT_ID, response.getPaymentId());

        assertEquals(
                new BigDecimal("500.00"),
                response.getRefundAmount()
        );

        assertEquals("SUCCESS", response.getRefundStatus());
        assertEquals("COMPLETED", response.getCancellationStatus());
        assertEquals(REFUND_REFERENCE, response.getRefundReference());

        assertNotNull(response.getCompletedAt());

        assertEquals(
                CancellationStatus.COMPLETED,
                cancellation.getStatus()
        );

        assertEquals(
                RefundStatus.SUCCESS,
                refund.getRefundStatus()
        );

        assertEquals(
                RefundAttemptStatus.SUCCESS,
                attempt.getAttemptStatus()
        );

        verify(refundRepository).save(refund);
        verify(cancellationRepository).save(cancellation);
    }

    // TEST 2: Failed refund

    @Test
    void shouldMarkRefundAndCancellationAsFailed() {

        RefundResponse response =
                refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(false),
                        authentication
                );

        assertNotNull(response);

        assertEquals("FAILED", response.getRefundStatus());
        assertEquals("FAILED", response.getCancellationStatus());

        assertNotNull(response.getCompletedAt());

        assertEquals(
                RefundStatus.FAILED,
                refund.getRefundStatus()
        );

        assertEquals(
                CancellationStatus.FAILED,
                cancellation.getStatus()
        );

        assertEquals(
                RefundAttemptStatus.FAILED,
                attempt.getAttemptStatus()
        );

        verify(refundRepository).save(refund);
        verify(cancellationRepository).save(cancellation);
    }

    // TEST 3: Duplicate successful callback

    @Test
    void shouldIgnoreDuplicateSuccessfulRefundCallback() {

        refund.setRefundStatus(RefundStatus.SUCCESS);
        attempt.setAttemptStatus(RefundAttemptStatus.SUCCESS);
        cancellation.setStatus(CancellationStatus.COMPLETED);

        RefundResponse response =
                refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                );

        assertEquals("SUCCESS", response.getRefundStatus());

        assertEquals(
                "This attempt's result was already processed.",
                response.getMessage()
        );

        verify(refundRepository, never()).save(refund);
        verify(cancellationRepository, never()).save(cancellation);
    }

    // TEST 4: Duplicate failed callback

    @Test
    void shouldIgnoreDuplicateFailedRefundCallback() {

        refund.setRefundStatus(RefundStatus.FAILED);
        attempt.setAttemptStatus(RefundAttemptStatus.FAILED);
        cancellation.setStatus(CancellationStatus.FAILED);

        RefundResponse response =
                refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(false),
                        authentication
                );

        assertEquals("FAILED", response.getRefundStatus());

        assertEquals(
                "This attempt's result was already processed.",
                response.getMessage()
        );

        verify(refundRepository, never()).save(refund);
        verify(cancellationRepository, never()).save(cancellation);
    }

    // TEST 5: Reject conflicting callback

    @Test
    void shouldRejectConflictingRefundCallback() {

        refund.setRefundStatus(RefundStatus.SUCCESS);
        attempt.setAttemptStatus(RefundAttemptStatus.SUCCESS);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(false),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "This refund attempt already has a different final result.",
                exception.getReason()
        );

        verify(refundRepository, never()).save(refund);
    }

    // TEST 6: Reject another user's refund

    @Test
    void shouldRejectRefundForAnotherUsersBooking() {

        when(bookingOwner.getId()).thenReturn(2L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.FORBIDDEN,
                exception.getStatusCode()
        );

        verify(refundRepository, never())
                .findByIdForUpdate(REFUND_ID);

        verify(refundRepository, never()).save(refund);
    }

    // TEST 7: Reject invalid refund reference

    @Test
    void shouldRejectInvalidRefundReference() {

        RefundResultRequest request = createRequest(true);
        request.setRefundReference("INVALID-REFERENCE");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        request,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                "Invalid refund reference.",
                exception.getReason()
        );

        verify(refundRepository, never()).save(refund);
    }

    // TEST 8: Reject refund if original payment failed

    @Test
    void shouldRejectRefundWhenOriginalPaymentFailed() {

        when(payment.getPaymentStatus())
                .thenReturn(PaymentStatus.FAILED);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                RefundStatus.INITIATED,
                refund.getRefundStatus()
        );

        verify(refundRepository, never()).save(refund);
        verify(cancellationRepository, never()).save(cancellation);
    }

    // TEST 9: Unknown refund ID

    @Test
    void shouldReturnNotFoundForUnknownRefund() {

        when(refundRepository.findById(999L))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        999L,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        verify(bookingRepository, never())
                .findByIdForUpdate(anyLong());
    }

    // TEST 10: Payment is not successful

    @Test
    void shouldNotChangeCancellationWhenPaymentIsNotSuccessful() {

        when(payment.getPaymentStatus())
                .thenReturn(PaymentStatus.PROCESSING);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        assertEquals(
                CancellationStatus.INITIATED,
                cancellation.getStatus()
        );

        verify(cancellationRepository, never()).save(cancellation);
    }

    // TEST 11: Missing authentication

    @Test
    void shouldRejectMissingAuthentication() {

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        null
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verify(userRepository, never())
                .findByEmail(anyString());

        verify(refundRepository, never())
                .save(refund);
    }

    // TEST 12: Authenticated user does not exist

    @Test
    void shouldReturnUnauthorizedWhenAuthenticatedUserDoesNotExist() {

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verify(refundRepository, never())
                .findById(REFUND_ID);

        verify(refundRepository, never())
                .save(refund);
    }

    // TEST 13: Booking cannot be locked

    @Test
    void shouldReturnNotFoundWhenBookingCannotBeLocked() {

        when(bookingRepository.findByIdForUpdate(BOOKING_ID))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        verify(refundRepository, never())
                .findByIdForUpdate(REFUND_ID);

        verify(refundRepository, never())
                .save(refund);
    }

    // TEST 14: Refund cannot be locked

    @Test
    void shouldReturnNotFoundWhenRefundCannotBeLocked() {

        when(refundRepository.findByIdForUpdate(REFUND_ID))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundService.processMockRefundAttemptResult(
                        REFUND_ID,
                        ATTEMPT_ID,
                        createRequest(true),
                        authentication
                )
        );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        verify(refundRepository, never())
                .save(refund);

        verify(cancellationRepository, never())
                .save(cancellation);
    }
}