
package com.railreserve.cancellation.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import com.railreserve.refund.entity.RefundStatus;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingStatus;
import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.enums.PassengerReservationStatus;
import com.railreserve.booking.repository.BookingPassengerRepository;
import com.railreserve.booking.repository.BookingRepository;

import com.railreserve.cancellation.dto.CancellationQuote;
import com.railreserve.cancellation.dto.CancellationRequest;
import com.railreserve.cancellation.entity.Cancellation;
import com.railreserve.cancellation.repository.CancellationRepository;

import com.railreserve.inventory.entity.RunInventoryControl;
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.inventory.repository.RunInventoryControlRepository;
import com.railreserve.inventory.repository.SeatAssignmentRepository;

import com.railreserve.payment.entity.Payment;
import com.railreserve.payment.entity.PaymentStatus;
import com.railreserve.payment.repository.PaymentRepository;

import com.railreserve.queue.service.QueueService;

import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.repository.RefundRepository;

import com.railreserve.train.entity.Coach;
import com.railreserve.train.entity.RouteStop;
import com.railreserve.train.entity.Seat;
import com.railreserve.train.entity.Train;
import com.railreserve.train.entity.TrainRun;

import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.repository.RefundAttemptRepository;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CancellationServiceTest {

    private static final Long BOOKING_ID = 10L;
    private static final Long PASSENGER_ID = 20L;
    private static final Long TRAIN_RUN_ID = 30L;
    private static final Long PAYMENT_ID = 40L;

    private static final String EMAIL = "owner@example.com";

    @Mock
    private BookingRepository bookingRepository;

    @Mock
    private BookingPassengerRepository passengerRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private RunInventoryControlRepository inventoryRepository;

    @Mock
    private SeatAssignmentRepository seatAssignmentRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private CancellationRepository cancellationRepository;

    @Mock
    private RefundRepository refundRepository;
    
    @Mock
    private RefundAttemptRepository refundAttemptRepository;

    @Mock
    private CancellationPolicyCalculator policyCalculator;

    @Mock
    private QueueService queueService;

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
    private TrainRun trainRun;

    @Mock
    private Train train;

    @Mock
    private RouteStop sourceStop;

    @Mock
    private RunInventoryControl inventoryControl;

    @Mock
    private Payment payment;

    @Mock
    private SeatAssignment assignment;

    @Mock
    private Seat seat;

    @Mock
    private Coach coach;

    @InjectMocks
    private CancellationService cancellationService;

    private final AtomicReference<BookingStatus> bookingStatus =
            new AtomicReference<>(BookingStatus.CONFIRMED);

    private final AtomicReference<PassengerReservationStatus> passengerStatus =
            new AtomicReference<>(PassengerReservationStatus.CONFIRMED);

    private CancellationQuote quote;


    @BeforeEach
    void setUp() {

        // Reset mutable state before every test.
        bookingStatus.set(BookingStatus.CONFIRMED);
        passengerStatus.set(PassengerReservationStatus.CONFIRMED);

        // Authentication.
        when(authentication.getName()).thenReturn(EMAIL);

        when(userRepository.findByEmail(EMAIL))
                .thenReturn(Optional.of(user));

        when(user.getId()).thenReturn(1L);

        // Booking owner.
        when(bookingOwner.getId()).thenReturn(1L);

        // Booking.
        when(booking.getId()).thenReturn(BOOKING_ID);
        when(booking.getPnr()).thenReturn("RRTEST000010");
        when(booking.getUser()).thenReturn(bookingOwner);

        when(booking.getBookingStatus())
                .thenAnswer(invocation -> bookingStatus.get());

        doAnswer(invocation -> {
            bookingStatus.set(invocation.getArgument(0));
            return null;
        }).when(booking).setBookingStatus(any(BookingStatus.class));

        when(bookingRepository.findByIdForUpdate(BOOKING_ID))
                .thenReturn(Optional.of(booking));

        // Passenger.
        when(passenger.getId()).thenReturn(PASSENGER_ID);
        when(passenger.getPassengerName()).thenReturn("Test Passenger");
        when(passenger.getFare()).thenReturn(new BigDecimal("1000.00"));

        when(passenger.getReservationStatus())
                .thenAnswer(invocation -> passengerStatus.get());

        doAnswer(invocation -> {
            passengerStatus.set(invocation.getArgument(0));
            return null;
        }).when(passenger).setReservationStatus(
                any(PassengerReservationStatus.class)
        );

        when(passengerRepository.findByBooking_Id(BOOKING_ID))
                .thenReturn(List.of(passenger));

        // Train run and train.
        when(booking.getTrainRun()).thenReturn(trainRun);
        when(booking.getSourceRouteStop()).thenReturn(sourceStop);

        when(trainRun.getId()).thenReturn(TRAIN_RUN_ID);

        when(trainRun.getJourneyDate())
                .thenReturn(LocalDate.of(2026, 11, 10));

        when(trainRun.getTrain()).thenReturn(train);
        when(train.getTrainType()).thenReturn("EXPRESS");

        // Source station departure.
        when(sourceStop.getDepartureTime())
                .thenReturn(LocalTime.of(20, 0));

        when(sourceStop.getDayOffset()).thenReturn(0);

        // Inventory coordination row.
        when(inventoryRepository.findByTrainRunIdForUpdate(TRAIN_RUN_ID))
                .thenReturn(Optional.of(inventoryControl));

        // Confirmed seat assignment.
        when(assignment.getStatus())
                .thenReturn(SeatAssignmentStatus.CONFIRMED);

        when(assignment.getSeat()).thenReturn(seat);
        when(seat.getCoach()).thenReturn(coach);
        when(coach.getClassType()).thenReturn("SL");

        when(seatAssignmentRepository.findByPassengerIdForUpdate(
                PASSENGER_ID
        )).thenReturn(List.of(assignment));

        // Successful payment.
        when(payment.getId()).thenReturn(PAYMENT_ID);

        when(payment.getPaymentStatus())
                .thenReturn(PaymentStatus.SUCCESS);

        when(payment.getAmount())
                .thenReturn(new BigDecimal("1000.00"));

        when(paymentRepository.findByBooking_Id(BOOKING_ID))
                .thenReturn(List.of(payment));

        // No previous refunds.
        when(refundRepository.findByPayment_Id(PAYMENT_ID))
                .thenReturn(List.of());

        // Mock cancellation policy:
        // Fare = 1000, charge = 100, refund = 900.
        quote = new CancellationQuote(
                new BigDecimal("1000.00"),
                new BigDecimal("100.00"),
                new BigDecimal("900.00"),
                "ORDINARY_CONFIRMED_TEST",
                "Test cancellation policy.",
                false
        );

        when(policyCalculator.calculate(
                any(BigDecimal.class),
                any(PassengerReservationStatus.class),
                anyString(),
                nullable(String.class),
                any(LocalDateTime.class),
                any(LocalDateTime.class)
        )).thenReturn(quote);

        // Simulate generated cancellation ID.
        when(cancellationRepository.save(any(Cancellation.class)))
                .thenAnswer(invocation -> {

                    Cancellation cancellation =
                            invocation.getArgument(0);

                    ReflectionTestUtils.setField(
                            cancellation,
                            "id",
                            201L
                    );

                    return cancellation;
                });

        // Simulate generated refund ID.
        when(refundRepository.save(any(Refund.class)))
                .thenAnswer(invocation -> {

                    Refund refund = invocation.getArgument(0);

                    ReflectionTestUtils.setField(
                            refund,
                            "id",
                            301L
                    );

                    return refund;
                });

        when(passengerRepository.save(any(BookingPassenger.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(bookingRepository.save(any(Booking.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        
        
    }


    @Test
    void confirmedPassengerCancellationShouldCreateRefundAndReleaseSeat() {

        CancellationRequest request = new CancellationRequest();
        request.setReason("Personal reason");

        var response = cancellationService.cancelPassenger(
                BOOKING_ID,
                PASSENGER_ID,
                request,
                authentication
        );

        assertNotNull(response);

        assertEquals(BOOKING_ID, response.bookingId());
        assertEquals(PASSENGER_ID, response.passengerId());

        assertEquals("CANCELLED", response.reservationStatus());
        assertEquals("CANCELLED", response.bookingStatus());

        assertEquals(
                new BigDecimal("900.00"),
                response.refundAmount()
        );

        assertEquals(201L, response.cancellationId());
        assertEquals(301L, response.refundId());

        assertEquals("INITIATED", response.refundStatus());

        verify(assignment).setStatus(
                SeatAssignmentStatus.CANCELLED
        );

        verify(assignment).setExpiresAt(null);

        verify(seatAssignmentRepository).save(assignment);

        verify(queueService).promoteAfterSeatRelease(
                TRAIN_RUN_ID,
                assignment
        );

        verify(cancellationRepository).save(any(Cancellation.class));
        verify(refundRepository).save(any(Refund.class));
        verify(bookingRepository).save(booking);
    }


    @Test
    void racPassengerCancellationShouldRemoveQueueEntry() {

        passengerStatus.set(PassengerReservationStatus.RAC);

        when(seatAssignmentRepository.findByPassengerIdForUpdate(
                PASSENGER_ID
        )).thenReturn(List.of());

        var response = cancellationService.cancelPassenger(
                BOOKING_ID,
                PASSENGER_ID,
                null,
                authentication
        );

        assertNotNull(response);

        assertEquals(
                "CANCELLED",
                response.reservationStatus()
        );

        verify(queueService).removePassengerFromQueue(
                TRAIN_RUN_ID,
                passenger
        );

        verify(queueService, never())
                .promoteAfterSeatRelease(anyLong(), any());
    }


    @Test
    void waitingListPassengerCancellationShouldRemoveQueueEntry() {

        passengerStatus.set(PassengerReservationStatus.WAITING);

        when(seatAssignmentRepository.findByPassengerIdForUpdate(
                PASSENGER_ID
        )).thenReturn(List.of());

        var response = cancellationService.cancelPassenger(
                BOOKING_ID,
                PASSENGER_ID,
                null,
                authentication
        );

        assertNotNull(response);

        assertEquals(
                "CANCELLED",
                response.reservationStatus()
        );

        verify(queueService).removePassengerFromQueue(
                TRAIN_RUN_ID,
                passenger
        );

        verify(queueService, never())
                .promoteAfterSeatRelease(anyLong(), any());
    }


    @Test
    void duplicateCancellationShouldBeRejected() {

        passengerStatus.set(PassengerReservationStatus.CANCELLED);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> cancellationService.cancelPassenger(
                        BOOKING_ID,
                        PASSENGER_ID,
                        null,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(inventoryRepository, never())
                .findByTrainRunIdForUpdate(anyLong());

        verify(cancellationRepository, never())
                .save(any(Cancellation.class));
    }


    @Test
    void anotherUserShouldNotCancelBooking() {

        when(bookingOwner.getId()).thenReturn(999L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> cancellationService.cancelPassenger(
                        BOOKING_ID,
                        PASSENGER_ID,
                        null,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.FORBIDDEN,
                exception.getStatusCode()
        );

        verify(passengerRepository, never())
                .findByBooking_Id(anyLong());

        verify(cancellationRepository, never())
                .save(any(Cancellation.class));
    }


    @Test
    void cancellationShouldFailWhenSuccessfulPaymentIsMissing() {

        when(paymentRepository.findByBooking_Id(BOOKING_ID))
                .thenReturn(List.of());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> cancellationService.cancelPassenger(
                        BOOKING_ID,
                        PASSENGER_ID,
                        null,
                        authentication
                )
        );

        assertEquals(
                HttpStatus.CONFLICT,
                exception.getStatusCode()
        );

        verify(cancellationRepository, never())
                .save(any(Cancellation.class));

        verify(refundRepository, never())
                .save(any(Refund.class));

        verify(queueService, never())
                .promoteAfterSeatRelease(anyLong(), any());
    }
    

@Test
void shouldReturnNotFoundWhenBookingDoesNotExist() {

    when(bookingRepository.findByIdForUpdate(BOOKING_ID))
            .thenReturn(Optional.empty());

    ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> cancellationService.cancelPassenger(
                    BOOKING_ID,
                    PASSENGER_ID,
                    null,
                    authentication
            )
    );

    assertEquals(
            HttpStatus.NOT_FOUND,
            exception.getStatusCode()
    );

    verify(passengerRepository, never())
            .findByBooking_Id(anyLong());

    verify(cancellationRepository, never())
            .save(any(Cancellation.class));
}

@Test
void shouldReturnNotFoundWhenPassengerDoesNotBelongToBooking() {

    when(passengerRepository.findByBooking_Id(BOOKING_ID))
            .thenReturn(List.of());

    ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> cancellationService.cancelPassenger(
                    BOOKING_ID,
                    PASSENGER_ID,
                    null,
                    authentication
            )
    );

    assertEquals(
            HttpStatus.NOT_FOUND,
            exception.getStatusCode()
    );

    verify(inventoryRepository, never())
            .findByTrainRunIdForUpdate(anyLong());

    verify(cancellationRepository, never())
            .save(any(Cancellation.class));

    verify(refundRepository, never())
            .save(any(Refund.class));
}

@Test
void shouldRejectCancellationWhenBookingIsNotConfirmed() {

    bookingStatus.set(BookingStatus.PENDING_PAYMENT);

    ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> cancellationService.cancelPassenger(
                    BOOKING_ID,
                    PASSENGER_ID,
                    null,
                    authentication
            )
    );

    assertEquals(
            HttpStatus.CONFLICT,
            exception.getStatusCode()
    );

    verify(passengerRepository, never())
            .findByBooking_Id(anyLong());

    verify(inventoryRepository, never())
            .findByTrainRunIdForUpdate(anyLong());

    verify(cancellationRepository, never())
            .save(any(Cancellation.class));

    verify(refundRepository, never())
            .save(any(Refund.class));
}

@Test
void shouldRejectCancellationWhenRefundExceedsRemainingPaymentAmount() {

    Refund existingRefund = mock(Refund.class);

    when(existingRefund.getRefundStatus())
            .thenReturn(RefundStatus.INITIATED);

    when(existingRefund.getRefundAmount())
            .thenReturn(new BigDecimal("200.00"));

    when(refundRepository.findByPayment_Id(PAYMENT_ID))
            .thenReturn(List.of(existingRefund));

    // Payment = 1000, existing committed refund = 200.
    // New calculated refund = 900.
    // Remaining refundable amount = 800.
    // Therefore, cancellation must be rejected.

    ResponseStatusException exception = assertThrows(
            ResponseStatusException.class,
            () -> cancellationService.cancelPassenger(
                    BOOKING_ID,
                    PASSENGER_ID,
                    null,
                    authentication
            )
    );

    assertEquals(
            HttpStatus.CONFLICT,
            exception.getStatusCode()
    );

    verify(seatAssignmentRepository, never())
            .save(any(SeatAssignment.class));

    verify(queueService, never())
            .promoteAfterSeatRelease(anyLong(), any());

    verify(cancellationRepository, never())
            .save(any(Cancellation.class));

    verify(refundRepository, never())
            .save(any(Refund.class));

    verify(passengerRepository, never())
            .save(any(BookingPassenger.class));
}

}
