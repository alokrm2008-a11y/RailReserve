
package com.railreserve.queue.service;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.enums.PassengerReservationStatus;
import com.railreserve.booking.repository.BookingPassengerRepository;

import com.railreserve.inventory.entity.RunInventoryControl;
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.inventory.repository.RunInventoryControlRepository;
import com.railreserve.inventory.repository.SeatAssignmentRepository;

import com.railreserve.queue.entity.RacEntry;
import com.railreserve.queue.entity.WaitlistEntry;
import com.railreserve.queue.enums.QueueEntryStatus;
import com.railreserve.queue.repository.RacEntryRepository;
import com.railreserve.queue.repository.WaitlistEntryRepository;

import com.railreserve.train.entity.TrainRun;
import com.railreserve.train.repository.TrainRunRepository;

@Service
public class QueueService {

    private static final int RAC_CAPACITY = 20;
    private static final int WAITLIST_CAPACITY = 100;

    private final RacEntryRepository racEntryRepository;
    private final WaitlistEntryRepository waitlistEntryRepository;
    private final BookingPassengerRepository passengerRepository;
    private final TrainRunRepository trainRunRepository;
    private final RunInventoryControlRepository inventoryRepository;
    private final SeatAssignmentRepository seatAssignmentRepository;

    // Validates whether a RAC passenger can use a released seat.
    private final QueueSeatValidator queueSeatValidator;

    public QueueService(
            RacEntryRepository racEntryRepository,
            WaitlistEntryRepository waitlistEntryRepository,
            BookingPassengerRepository passengerRepository,
            TrainRunRepository trainRunRepository,
            RunInventoryControlRepository inventoryRepository,
            SeatAssignmentRepository seatAssignmentRepository,
            QueueSeatValidator queueSeatValidator) {

        this.racEntryRepository = racEntryRepository;
        this.waitlistEntryRepository = waitlistEntryRepository;
        this.passengerRepository = passengerRepository;
        this.trainRunRepository = trainRunRepository;
        this.inventoryRepository = inventoryRepository;
        this.seatAssignmentRepository = seatAssignmentRepository;
        this.queueSeatValidator = queueSeatValidator;
    }

    // -------------------------------------------------
    // 1. ADD PASSENGER TO RAC
    // -------------------------------------------------

    @Transactional
    public RacEntry addToRac(Long trainRunId, Long passengerId) {

        acquireInventoryLock(trainRunId);

        TrainRun trainRun = findTrainRun(trainRunId);

        BookingPassenger passenger = findPassenger(passengerId);

        validatePassengerForQueue(passenger, trainRunId);

        validateNoActiveQueueEntry(passengerId);

        List<RacEntry> activeRacEntries =
                racEntryRepository.findActiveEntriesForUpdate(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );

        if (activeRacEntries.size() >= RAC_CAPACITY) {
            throw new IllegalStateException("RAC queue is full");
        }

        Long nextPosition =
                racEntryRepository.findMaximumPosition(trainRunId) + 1L;

        RacEntry entry = new RacEntry();

        entry.setTrainRun(trainRun);
        entry.setBookingPassenger(passenger);
        entry.setPosition(nextPosition);
        entry.setStatus(QueueEntryStatus.ACTIVE);

        passenger.setReservationStatus(
                PassengerReservationStatus.RAC
        );

        passengerRepository.save(passenger);

        return racEntryRepository.save(entry);
    }

    // -------------------------------------------------
    // 2. ADD PASSENGER TO WAITING LIST
    // -------------------------------------------------

    @Transactional
    public WaitlistEntry addToWaitlist(
            Long trainRunId,
            Long passengerId) {

        acquireInventoryLock(trainRunId);

        TrainRun trainRun = findTrainRun(trainRunId);

        BookingPassenger passenger = findPassenger(passengerId);

        validatePassengerForQueue(passenger, trainRunId);

        validateNoActiveQueueEntry(passengerId);

        List<RacEntry> activeRacEntries =
                racEntryRepository.findActiveEntriesForUpdate(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );

        if (activeRacEntries.size() < RAC_CAPACITY) {
            throw new IllegalStateException(
                    "RAC has available capacity. Add passenger to RAC first."
            );
        }

        List<WaitlistEntry> activeWaitlistEntries =
                waitlistEntryRepository.findActiveEntriesForUpdate(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );

        if (activeWaitlistEntries.size() >= WAITLIST_CAPACITY) {
            throw new IllegalStateException("Waiting List is full");
        }

        Long nextPosition =
                waitlistEntryRepository.findMaximumPosition(trainRunId) + 1L;

        WaitlistEntry entry = new WaitlistEntry();

        entry.setTrainRun(trainRun);
        entry.setBookingPassenger(passenger);
        entry.setPosition(nextPosition);
        entry.setStatus(QueueEntryStatus.ACTIVE);

        passenger.setReservationStatus(
                PassengerReservationStatus.WAITING
        );

        passengerRepository.save(passenger);

        return waitlistEntryRepository.save(entry);
    }

    // -------------------------------------------------
    // 3. PROMOTE RAC AFTER SEAT RELEASE
    // -------------------------------------------------

    @Transactional
    public Optional<BookingPassenger> promoteAfterSeatRelease(
            Long trainRunId,
            SeatAssignment releasedAssignment) {

        // Always acquire the inventory lock first.
        acquireInventoryLock(trainRunId);

        // Validate the released assignment.
        if (releasedAssignment == null
                || releasedAssignment.getTrainRun() == null
                || !trainRunId.equals(
                        releasedAssignment.getTrainRun().getId())) {

            throw new IllegalArgumentException(
                    "Released assignment does not belong to this train run"
            );
        }

        if (releasedAssignment.getStatus() != SeatAssignmentStatus.CANCELLED
                && releasedAssignment.getStatus()
                        != SeatAssignmentStatus.RELEASED) {

            throw new IllegalStateException(
                    "Seat assignment must be cancelled or released before promotion"
            );
        }

        // Fetch active RAC entries in FIFO order.
        List<RacEntry> activeRacEntries =
                racEntryRepository.findActiveEntriesForUpdate(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );

        if (activeRacEntries.isEmpty()) {
            return Optional.empty();
        }

        // Find the first RAC passenger eligible for this seat.
        RacEntry selectedRacEntry = null;

        for (RacEntry entry : activeRacEntries) {

            BookingPassenger candidate =
                    entry.getBookingPassenger();

            boolean eligible =
                    queueSeatValidator.canAssignReleasedSeat(
                            candidate,
                            releasedAssignment
                    );

            if (eligible) {
                selectedRacEntry = entry;
                break;
            }
        }

        // Nobody in RAC can safely use this released seat.
        // Leave all queue entries unchanged.
        if (selectedRacEntry == null) {
            return Optional.empty();
        }

        BookingPassenger racPassenger =
                selectedRacEntry.getBookingPassenger();

        // Preserve historical RAC entry.
        selectedRacEntry.setStatus(
                QueueEntryStatus.PROMOTED
        );

        racEntryRepository.save(selectedRacEntry);

        // Update authoritative passenger status.
        racPassenger.setReservationStatus(
                PassengerReservationStatus.CONFIRMED
        );

        passengerRepository.save(racPassenger);

        // Create a confirmed assignment for the passenger's
        // own booked journey segment.
        SeatAssignment confirmedAssignment = new SeatAssignment();

        confirmedAssignment.setTrainRun(
                releasedAssignment.getTrainRun()
        );

        confirmedAssignment.setSeat(
                releasedAssignment.getSeat()
        );

        confirmedAssignment.setBookingPassenger(
                racPassenger
        );

        confirmedAssignment.setFromRouteStop(
                racPassenger.getBooking().getSourceRouteStop()
        );

        confirmedAssignment.setToRouteStop(
                racPassenger.getBooking().getDestinationRouteStop()
        );

        confirmedAssignment.setStatus(
                SeatAssignmentStatus.CONFIRMED
        );

        confirmedAssignment.setExpiresAt(null);

        seatAssignmentRepository.save(confirmedAssignment);

        // One active RAC position has become available.
        // Promote the first Waiting List passenger into RAC.
        promoteWaitlistToRac(trainRunId);

        return Optional.of(racPassenger);
    }

    // -------------------------------------------------
    // 4. PROMOTE FIRST WAITING LIST PASSENGER TO RAC
    // -------------------------------------------------

    private Optional<WaitlistEntry> promoteWaitlistToRac(
            Long trainRunId) {

        List<WaitlistEntry> activeWaitlistEntries =
                waitlistEntryRepository.findActiveEntriesForUpdate(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );

        if (activeWaitlistEntries.isEmpty()) {
            return Optional.empty();
        }

        List<RacEntry> activeRacEntries =
                racEntryRepository.findActiveEntriesForUpdate(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );

        // Never exceed RAC capacity.
        if (activeRacEntries.size() >= RAC_CAPACITY) {
            return Optional.empty();
        }

        // First active Waiting List entry = FIFO passenger.
        WaitlistEntry waitlistEntry =
                activeWaitlistEntries.get(0);

        BookingPassenger passenger =
                waitlistEntry.getBookingPassenger();

        // Preserve historical Waiting List entry.
        waitlistEntry.setStatus(
                QueueEntryStatus.PROMOTED
        );

        waitlistEntryRepository.save(waitlistEntry);

        // Update passenger status.
        passenger.setReservationStatus(
                PassengerReservationStatus.RAC
        );

        passengerRepository.save(passenger);

        // Create a new active RAC entry.
        Long nextRacPosition =
                racEntryRepository.findMaximumPosition(trainRunId) + 1L;

        RacEntry newRacEntry = new RacEntry();

        newRacEntry.setTrainRun(
                waitlistEntry.getTrainRun()
        );

        newRacEntry.setBookingPassenger(passenger);

        newRacEntry.setPosition(nextRacPosition);

        newRacEntry.setStatus(
                QueueEntryStatus.ACTIVE
        );

        racEntryRepository.save(newRacEntry);

        return Optional.of(waitlistEntry);
    }

    // -------------------------------------------------
    // 5. GET ACTIVE RAC ENTRIES
    // -------------------------------------------------

    @Transactional(readOnly = true)
    public List<RacEntry> getActiveRacEntries(Long trainRunId) {

        return racEntryRepository
                .findByTrainRun_IdAndStatusOrderByPositionAsc(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );
    }

    // -------------------------------------------------
    // 6. GET ACTIVE WAITING LIST ENTRIES
    // -------------------------------------------------

    @Transactional(readOnly = true)
    public List<WaitlistEntry> getActiveWaitlistEntries(
            Long trainRunId) {

        return waitlistEntryRepository
                .findByTrainRun_IdAndStatusOrderByPositionAsc(
                        trainRunId,
                        QueueEntryStatus.ACTIVE
                );
    }

    // -------------------------------------------------
    // PRIVATE VALIDATION AND LOCKING METHODS
    // -------------------------------------------------

    private RunInventoryControl acquireInventoryLock(
            Long trainRunId) {

        if (trainRunId == null) {
            throw new IllegalArgumentException(
                    "Train run ID cannot be null"
            );
        }

        return inventoryRepository.findByTrainRunIdForUpdate(
                trainRunId
        ).orElseThrow(() ->
                new IllegalStateException(
                        "Inventory control record not found"
                )
        );
    }

    private TrainRun findTrainRun(Long trainRunId) {

        return trainRunRepository.findById(trainRunId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Train run not found"
                        )
                );
    }

    private BookingPassenger findPassenger(Long passengerId) {

        if (passengerId == null) {
            throw new IllegalArgumentException(
                    "Passenger ID cannot be null"
            );
        }

        return passengerRepository.findById(passengerId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Booking passenger not found"
                        )
                );
    }

    private void validatePassengerForQueue(
            BookingPassenger passenger,
            Long trainRunId) {

        if (passenger.getBooking() == null
                || passenger.getBooking().getTrainRun() == null
                || !trainRunId.equals(
                        passenger.getBooking().getTrainRun().getId())) {

            throw new IllegalArgumentException(
                    "Passenger does not belong to this train run"
            );
        }

        if (passenger.getReservationStatus()
                != PassengerReservationStatus.PENDING) {

            throw new IllegalStateException(
                    "Only passengers with PENDING status can enter a queue"
            );
        }
    }

    private void validateNoActiveQueueEntry(Long passengerId) {

        boolean alreadyInRac =
                racEntryRepository
                        .findByBookingPassenger_IdAndStatus(
                                passengerId,
                                QueueEntryStatus.ACTIVE
                        )
                        .isPresent();

        boolean alreadyInWaitlist =
                waitlistEntryRepository
                        .findByBookingPassenger_IdAndStatus(
                                passengerId,
                                QueueEntryStatus.ACTIVE
                        )
                        .isPresent();

        if (alreadyInRac || alreadyInWaitlist) {
            throw new IllegalStateException(
                    "Passenger already has an active queue entry"
            );
        }
    }
    
    @Transactional
    public void removePassengerFromQueue(
            Long trainRunId,
            BookingPassenger passenger
    ) {
        acquireInventoryLock(trainRunId);

        if (passenger == null || passenger.getId() == null) {
            throw new IllegalArgumentException(
                    "Passenger is required."
            );
        }

        // First, check the active RAC entry.
        Optional<RacEntry> racEntry =
                racEntryRepository
                        .findByBookingPassenger_IdAndStatus(
                                passenger.getId(),
                                QueueEntryStatus.ACTIVE
                        );

        if (racEntry.isPresent()) {
            RacEntry entry = racEntry.get();

            if (!trainRunId.equals(entry.getTrainRun().getId())) {
                throw new IllegalStateException(
                        "RAC entry belongs to another train run."
                );
            }

            entry.setStatus(QueueEntryStatus.REMOVED);
            racEntryRepository.save(entry);

            // Fill the vacant RAC position from Waiting List.
            promoteWaitlistToRac(trainRunId);
            return;
        }

        // If no RAC entry exists, check Waiting List.
        Optional<WaitlistEntry> waitlistEntry =
                waitlistEntryRepository
                        .findByBookingPassenger_IdAndStatus(
                                passenger.getId(),
                                QueueEntryStatus.ACTIVE
                        );

        if (waitlistEntry.isPresent()) {
            WaitlistEntry entry = waitlistEntry.get();

            if (!trainRunId.equals(entry.getTrainRun().getId())) {
                throw new IllegalStateException(
                        "Waiting List entry belongs to another train run."
                );
            }

            entry.setStatus(QueueEntryStatus.REMOVED);
            waitlistEntryRepository.save(entry);
            return;
        }

        // Neither active entry exists: reject the cancellation.
        throw new IllegalStateException(
                "No active RAC or Waiting List entry found for passenger."
        );
    }
}
