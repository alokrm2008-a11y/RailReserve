
package com.railreserve.queue.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoSettings;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.inventory.repository.SeatAssignmentRepository;
import com.railreserve.train.entity.RouteStop;
import com.railreserve.train.entity.Train;
import com.railreserve.train.entity.TrainRun;

@MockitoSettings(strictness = Strictness.LENIENT)
@ExtendWith(MockitoExtension.class)
class QueueSeatValidatorTest {

    @Mock
    private SeatAssignmentRepository assignmentRepository;

    @InjectMocks
    private QueueSeatValidator validator;

    private BookingPassenger passenger;
    private SeatAssignment releasedAssignment;

    private Booking booking;
    private TrainRun trainRun;
    private Train train;
    private RouteStop source;
    private RouteStop destination;

    @BeforeEach
    void setUp() {

        passenger = mock(BookingPassenger.class);
        booking = mock(Booking.class);

        trainRun = mock(TrainRun.class);
        train = mock(Train.class);

        source = mock(RouteStop.class);
        destination = mock(RouteStop.class);

        releasedAssignment = mock(SeatAssignment.class);

        // Passenger's booking
        when(passenger.getBooking()).thenReturn(booking);

        // Booking's train run and route
        when(booking.getTrainRun()).thenReturn(trainRun);
        when(booking.getSourceRouteStop()).thenReturn(source);
        when(booking.getDestinationRouteStop()).thenReturn(destination);

        // Train run
        when(trainRun.getId()).thenReturn(1L);
        when(trainRun.getTrain()).thenReturn(train);

        when(train.getId()).thenReturn(10L);

        // Passenger's journey: stop 1 -> stop 3
        when(source.getStopSequence()).thenReturn(1);
        when(destination.getStopSequence()).thenReturn(3);

        when(source.getTrain()).thenReturn(train);
        when(destination.getTrain()).thenReturn(train);

        // Released assignment
        when(releasedAssignment.getTrainRun()).thenReturn(trainRun);
        when(releasedAssignment.getStatus())
                .thenReturn(SeatAssignmentStatus.RELEASED);

        var seat = mock(com.railreserve.train.entity.Seat.class);

        when(releasedAssignment.getSeat()).thenReturn(seat);
        when(seat.getId()).thenReturn(5L);
    }

    @Test
    void shouldAllowAssignmentWhenNoOverlappingReservationExists() {

        when(assignmentRepository.countOverlappingAssignments(
                eq(1L),
                eq(5L),
                eq(1),
                eq(3),
                any(LocalDateTime.class),
                eq(SeatAssignmentStatus.CONFIRMED),
                eq(SeatAssignmentStatus.HELD)
        )).thenReturn(0L);

        boolean result = validator.canAssignReleasedSeat(
                passenger,
                releasedAssignment
        );

        assertTrue(result);

        verify(assignmentRepository).countOverlappingAssignments(
                eq(1L),
                eq(5L),
                eq(1),
                eq(3),
                any(LocalDateTime.class),
                eq(SeatAssignmentStatus.CONFIRMED),
                eq(SeatAssignmentStatus.HELD)
        );

        System.out.println(
                "Released seat accepted: no overlapping assignment."
        );
    }

    @Test
    void shouldRejectAssignmentWhenOverlappingReservationExists() {

        when(assignmentRepository.countOverlappingAssignments(
                eq(1L),
                eq(5L),
                eq(1),
                eq(3),
                any(LocalDateTime.class),
                eq(SeatAssignmentStatus.CONFIRMED),
                eq(SeatAssignmentStatus.HELD)
        )).thenReturn(1L);

        boolean result = validator.canAssignReleasedSeat(
                passenger,
                releasedAssignment
        );

        assertFalse(result);

        System.out.println(
                "Released seat rejected: overlapping assignment exists."
        );
    }

    @Test
    void shouldRejectAssignmentWhenStatusIsNotReleased() {

        when(releasedAssignment.getStatus())
                .thenReturn(SeatAssignmentStatus.CONFIRMED);

        boolean result = validator.canAssignReleasedSeat(
                passenger,
                releasedAssignment
        );

        assertFalse(result);

        verifyNoInteractions(assignmentRepository);

        System.out.println(
                "Confirmed assignment correctly rejected."
        );
    }

    @Test
    void shouldRejectPassengerFromDifferentTrainRun() {

        TrainRun differentRun = mock(TrainRun.class);

        when(differentRun.getId()).thenReturn(2L);
        when(booking.getTrainRun()).thenReturn(differentRun);

        boolean result = validator.canAssignReleasedSeat(
                passenger,
                releasedAssignment
        );

        assertFalse(result);

        verifyNoInteractions(assignmentRepository);

        System.out.println(
                "Passenger from another train run correctly rejected."
        );
    }

    @Test
    void shouldRejectInvalidJourneyOrder() {

        when(source.getStopSequence()).thenReturn(3);
        when(destination.getStopSequence()).thenReturn(1);

        boolean result = validator.canAssignReleasedSeat(
                passenger,
                releasedAssignment
        );

        assertFalse(result);

        verifyNoInteractions(assignmentRepository);

        System.out.println(
                "Invalid source/destination order correctly rejected."
        );
    }

    @Test
    void shouldRejectNullPassenger() {

        boolean result = validator.canAssignReleasedSeat(
                null,
                releasedAssignment
        );

        assertFalse(result);

        verifyNoInteractions(assignmentRepository);
    }
}
