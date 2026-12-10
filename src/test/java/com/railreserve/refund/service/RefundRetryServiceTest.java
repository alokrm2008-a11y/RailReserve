
package com.railreserve.refund.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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

import com.railreserve.refund.dto.RefundRetryResponse;
import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.entity.RefundAttemptStatus;
import com.railreserve.refund.entity.RefundStatus;
import com.railreserve.refund.repository.RefundAttemptRepository;
import com.railreserve.refund.repository.RefundRepository;

import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class RefundRetryServiceTest {

    @Mock
    private RefundRepository refundRepository;

    @Mock
    private RefundAttemptRepository refundAttemptRepository;

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private CancellationRepository cancellationRepository;

    @Mock
    private Authentication authentication;

    @Mock
    private User user;

    @Mock
    private Booking booking;

    @Mock
    private BookingPassenger passenger;

    @Mock
    private Payment payment;

    @InjectMocks
    private RefundRetryService refundRetryService;

    private Refund refund;
    private Cancellation cancellation;
    private RefundAttempt failedAttempt;

    private static final Long REFUND_ID = 101L;
    private static final Long BOOKING_ID = 10L;
    private static final String EMAIL = "test@example.com";

    @BeforeEach
    void setUp() {

        // Authentication and user
        lenient().when(authentication.getName())
                .thenReturn(EMAIL);

        lenient().when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.of(user));

        lenient().when(user.getId())
                .thenReturn(1L);

        // Booking
        lenient().when(booking.getId())
                .thenReturn(BOOKING_ID);

        lenient().when(booking.getUser())
                .thenReturn(user);

        lenient().when(bookingRepository.findByIdForUpdate(BOOKING_ID))
                .thenReturn(Optional.of(booking));

        // Booking passenger
        lenient().when(passenger.getBooking())
                .thenReturn(booking);

        // Cancellation
        cancellation = new Cancellation();

        ReflectionTestUtils.setField(
                cancellation,
                "id",
                201L
        );

        cancellation.setBookingPassenger(passenger);
        cancellation.setStatus(CancellationStatus.FAILED);

        // Original payment was successful
        lenient().when(payment.getPaymentStatus())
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
        refund.setRefundStatus(RefundStatus.FAILED);

        // Initial refund lookup
        lenient().when(refundRepository.findById(REFUND_ID))
                .thenReturn(Optional.of(refund));

        // Lock and re-read the refund
        lenient().when(refundRepository.findByIdForUpdate(REFUND_ID))
                .thenReturn(Optional.of(refund));

        // Previous failed refund attempt
        failedAttempt = new RefundAttempt();

        failedAttempt.setRefund(refund);
        failedAttempt.setAttemptNumber(1);
        failedAttempt.setIdempotencyKey("old-key");
        failedAttempt.setAttemptStatus(
                RefundAttemptStatus.FAILED
        );

        // Latest attempt lookup
        lenient().when(
                refundAttemptRepository.findByRefundIdForUpdate(
                        REFUND_ID
                )
        ).thenReturn(List.of(failedAttempt));
    }

    // ---------------------------------------------------------
    // TEST 1: Successful retry after a failed refund
    // ---------------------------------------------------------

    @Test
    void failedRefundShouldCreateNextAttemptWithNewKey() {

        when(refundAttemptRepository.save(any(RefundAttempt.class)))
                .thenAnswer(invocation -> {

                    RefundAttempt attempt =
                            invocation.getArgument(0);

                    ReflectionTestUtils.setField(
                            attempt,
                            "id",
                            202L
                    );

                    return attempt;
                });

        RefundRetryResponse response =
                refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                );

        // Response assertions
        assertEquals(REFUND_ID, response.getRefundId());
        assertEquals(202L, response.getAttemptId());
        assertEquals(2, response.getAttemptNumber());

        assertEquals(
                "INITIATED",
                response.getAttemptStatus()
        );

        assertEquals(
                "INITIATED",
                response.getRefundStatus()
        );

        // Entity state assertions
        assertEquals(
                RefundStatus.INITIATED,
                refund.getRefundStatus()
        );

        assertEquals(
                CancellationStatus.INITIATED,
                cancellation.getStatus()
        );

        // Verify new attempt
        verify(refundAttemptRepository).save(
                argThat(attempt ->
                        attempt.getRefund() == refund
                        && attempt.getAttemptNumber() == 2
                        && attempt.getAttemptStatus()
                                == RefundAttemptStatus.INITIATED
                        && attempt.getIdempotencyKey() != null
                        && !attempt.getIdempotencyKey()
                                .equals("old-key")
                )
        );

        // Verify refund and cancellation were saved
        verify(refundRepository).save(refund);
        verify(cancellationRepository).save(cancellation);
    }

    // ---------------------------------------------------------
    // TEST 2: Successful refund must not be retried
    // ---------------------------------------------------------

    @Test
    void successfulRefundMustNotBeRetried() {

        refund.setRefundStatus(RefundStatus.SUCCESS);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }

    // ---------------------------------------------------------
    // TEST 3: Latest attempt must be FAILED
    // ---------------------------------------------------------

    @Test
    void latestAttemptMustBeFailed() {

        failedAttempt.setAttemptStatus(
                RefundAttemptStatus.PROCESSING
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }

    // ---------------------------------------------------------
    // TEST 4: UNKNOWN attempt must not be retried
    // ---------------------------------------------------------

    @Test
    void unknownAttemptMustNotBeRetriedAutomatically() {

        failedAttempt.setAttemptStatus(
                RefundAttemptStatus.UNKNOWN
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }

    // ---------------------------------------------------------
    // TEST 5: Missing previous attempt must reject retry
    // ---------------------------------------------------------

    @Test
    void missingPreviousAttemptMustRejectRetry() {

        when(
                refundAttemptRepository.findByRefundIdForUpdate(
                        REFUND_ID
                )
        ).thenReturn(List.of());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }

    // ---------------------------------------------------------
    // TEST 6: Null authentication must be rejected
    // ---------------------------------------------------------

    @Test
    void unauthenticatedRequestMustBeRejected() {

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        null
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(userRepository);

        verify(refundRepository, never())
                .save(any(Refund.class));

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));

        verify(cancellationRepository, never())
                .save(any(Cancellation.class));
    }

    // ---------------------------------------------------------
    // TEST 7: Blank authentication name must be rejected
    // ---------------------------------------------------------

    @Test
    void blankAuthenticationNameMustBeRejected() {

        when(authentication.getName()).thenReturn(" ");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verifyNoInteractions(userRepository);

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }

    // ---------------------------------------------------------
    // TEST 8: Missing authenticated user must be rejected
    // ---------------------------------------------------------

    @Test
    void missingUserMustBeRejected() {

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );

        verify(refundRepository, never())
                .findById(anyLong());

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }

    // ---------------------------------------------------------
    // TEST 9: Missing refund must return NOT_FOUND
    // ---------------------------------------------------------

    @Test
    void missingRefundMustReturnNotFound() {

        when(refundRepository.findById(REFUND_ID))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        verify(bookingRepository, never())
                .findByIdForUpdate(anyLong());

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }
    

    // ---------------------------------------------------------
    // TEST 10: Another user's refund must be forbidden
    // ---------------------------------------------------------

    @Test
    void anotherUsersRefundMustBeForbidden() {

        User anotherUser = mock(User.class);

        when(anotherUser.getId()).thenReturn(2L);

        when(booking.getUser()).thenReturn(anotherUser);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.FORBIDDEN,
                exception.getStatusCode()
        );

        verify(refundRepository, never())
                .findByIdForUpdate(anyLong());

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));

        verify(refundRepository, never())
                .save(any(Refund.class));

        verify(cancellationRepository, never())
                .save(any(Cancellation.class));
    }

    // ---------------------------------------------------------
    // TEST 11: Original payment must be successful
    // ---------------------------------------------------------

    @Test
    void unsuccessfulOriginalPaymentMustRejectRetry() {

        when(payment.getPaymentStatus())
                .thenReturn(PaymentStatus.FAILED);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(refundAttemptRepository, never())
                .findByRefundIdForUpdate(anyLong());

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));

        verify(refundRepository, never())
                .save(any(Refund.class));

        verify(cancellationRepository, never())
                .save(any(Cancellation.class));
    }

    // ---------------------------------------------------------
    // TEST 12: Missing booking must return NOT_FOUND
    // ---------------------------------------------------------

    @Test
    void missingBookingMustReturnNotFound() {

        when(bookingRepository.findByIdForUpdate(BOOKING_ID))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.NOT_FOUND,
                exception.getStatusCode()
        );

        verify(refundRepository, never())
                .findByIdForUpdate(anyLong());

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));
    }

    // ---------------------------------------------------------
    // TEST 13: Maximum attempt number must reject retry
    // ---------------------------------------------------------

    @Test
    void maximumAttemptNumberMustRejectRetry() {

        failedAttempt.setAttemptNumber(Integer.MAX_VALUE);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> refundRetryService.retryRefund(
                        REFUND_ID,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(refundAttemptRepository, never())
                .save(any(RefundAttempt.class));

        verify(refundRepository, never())
                .save(any(Refund.class));

        verify(cancellationRepository, never())
                .save(any(Cancellation.class));
    }

    
    
}
