
package com.railreserve.queue.service;

import java.time.LocalDateTime;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.inventory.repository.SeatAssignmentRepository;
import com.railreserve.train.entity.RouteStop;
import com.railreserve.train.entity.Train;

@Component
public class QueueSeatValidator {

    private final SeatAssignmentRepository assignmentRepository;

    public QueueSeatValidator(
            SeatAssignmentRepository assignmentRepository) {
        this.assignmentRepository = assignmentRepository;
    }

    public boolean canAssignReleasedSeat(
            BookingPassenger passenger,
            SeatAssignment releasedAssignment) {

        // 1. Basic null validation
        if (passenger == null
                || passenger.getBooking() == null
                || releasedAssignment == null
                || releasedAssignment.getSeat() == null
                || releasedAssignment.getTrainRun() == null) {
            return false;
        }

        // 2. Assignment must genuinely be released
        SeatAssignmentStatus status = releasedAssignment.getStatus();

        if (status != SeatAssignmentStatus.CANCELLED
                && status != SeatAssignmentStatus.RELEASED) {
            return false;
        }

        var booking = passenger.getBooking();

        // 3. Both journeys must belong to the same train run
        if (booking.getTrainRun() == null
                || !Objects.equals(
                        booking.getTrainRun().getId(),
                        releasedAssignment.getTrainRun().getId())) {
            return false;
        }

        // 4. Get the passenger's requested journey segment
        RouteStop source = booking.getSourceRouteStop();
        RouteStop destination = booking.getDestinationRouteStop();

        if (source == null || destination == null
                || source.getStopSequence() == null
                || destination.getStopSequence() == null) {
            return false;
        }

        int sourceSequence = source.getStopSequence();
        int destinationSequence = destination.getStopSequence();

        // 5. Source must come before destination
        if (sourceSequence >= destinationSequence) {
            return false;
        }

        // 6. Both route stops must belong to the run's train
        Train runTrain = releasedAssignment.getTrainRun().getTrain();

        if (runTrain == null
                || source.getTrain() == null
                || destination.getTrain() == null) {
            return false;
        }

        Long runTrainId = runTrain.getId();

        if (!Objects.equals(source.getTrain().getId(), runTrainId)
                || !Objects.equals(
                        destination.getTrain().getId(), runTrainId)) {
            return false;
        }

        // 7. Check whether another active assignment overlaps.
        // Use the same local time basis as BookingService.
        LocalDateTime now = LocalDateTime.now();

        long conflicts = assignmentRepository.countOverlappingAssignments(
                releasedAssignment.getTrainRun().getId(),
                releasedAssignment.getSeat().getId(),
                sourceSequence,
                destinationSequence,
                now,
                SeatAssignmentStatus.CONFIRMED,
                SeatAssignmentStatus.HELD
        );

        return conflicts == 0;
    }
}
