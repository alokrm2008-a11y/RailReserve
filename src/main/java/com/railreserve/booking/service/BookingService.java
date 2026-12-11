
package com.railreserve.booking.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.booking.dto.BookingRequest;
import com.railreserve.booking.dto.BookingResponse;
import com.railreserve.booking.dto.PassengerRequest;
import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.entity.BookingStatus;
import com.railreserve.booking.enums.PassengerReservationStatus;
import com.railreserve.booking.repository.BookingPassengerRepository;
import com.railreserve.booking.repository.BookingRepository;
import com.railreserve.inventory.entity.RunInventoryControl;
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.inventory.repository.RunInventoryControlRepository;
import com.railreserve.inventory.repository.SeatAssignmentRepository;
import com.railreserve.train.entity.Coach;
import com.railreserve.train.entity.RouteStop;
import com.railreserve.train.entity.Seat;
import com.railreserve.train.entity.TrainRun;
import com.railreserve.train.repository.RouteStopRepository;
import com.railreserve.train.repository.SeatRepository;
import com.railreserve.train.repository.TrainRunRepository;
import com.railreserve.train.service.FareCalculationService;
import com.railreserve.user.entity.User;
import com.railreserve.user.repository.UserRepository;

@Service
public class BookingService {

    private static final int HOLD_DURATION_MINUTES = 10;

    private final BookingRepository bookingRepository;
    private final BookingPassengerRepository passengerRepository;
    private final SeatAssignmentRepository seatAssignmentRepository;
    private final RunInventoryControlRepository inventoryRepository;
    private final UserRepository userRepository;
    private final TrainRunRepository trainRunRepository;
    private final RouteStopRepository routeStopRepository;
    private final SeatRepository seatRepository;
    private final FareCalculationService fareCalculationService;

    public BookingService(
            BookingRepository bookingRepository,
            BookingPassengerRepository passengerRepository,
            SeatAssignmentRepository seatAssignmentRepository,
            RunInventoryControlRepository inventoryRepository,
            UserRepository userRepository,
            TrainRunRepository trainRunRepository,
            RouteStopRepository routeStopRepository,
            SeatRepository seatRepository,
            FareCalculationService fareCalculationService) {

        this.bookingRepository = bookingRepository;
        this.passengerRepository = passengerRepository;
        this.seatAssignmentRepository = seatAssignmentRepository;
        this.inventoryRepository = inventoryRepository;
        this.userRepository = userRepository;
        this.trainRunRepository = trainRunRepository;
        this.routeStopRepository = routeStopRepository;
        this.seatRepository = seatRepository;
        this.fareCalculationService = fareCalculationService;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BookingResponse createBooking(
            BookingRequest request,
            String authenticatedEmail) {

        // 1. Validate the incoming request.
        validateRequest(request);

        // 2. Resolve booking owner from authenticated identity.
        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            throw new IllegalArgumentException(
                    "Authenticated user identity is required"
            );
        }

        String normalizedEmail = authenticatedEmail
                .trim()
                .toLowerCase(Locale.ROOT);

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Authenticated user not found"
                        )
                );

        if (user.getStatus() == null
                || !"ACTIVE".equalsIgnoreCase(user.getStatus().name())) {
            throw new IllegalArgumentException(
                    "User account is not active"
            );
        }

        // 3. Acquire the inventory lock before checking seat availability.
        RunInventoryControl inventory =
                inventoryRepository.findByTrainRunIdForUpdate(
                        request.getTrainRunId()
                ).orElseThrow(() ->
                        new IllegalStateException(
                                "Inventory control record not found for train run"
                        )
                );

        // Keep the managed lock entity referenced until transaction completion.
        if (inventory.getTrainRunId() == null) {
            throw new IllegalStateException(
                    "Invalid inventory control record"
            );
        }

        // 4. Load the train run.
        TrainRun trainRun = trainRunRepository.findById(
                request.getTrainRunId()
        ).orElseThrow(() ->
                new IllegalArgumentException("Train run not found")
        );

        if (!"OPEN".equalsIgnoreCase(trainRun.getStatus())) {
            throw new IllegalStateException(
                    "Train run is not available for booking"
            );
        }

        Long trainId = trainRun.getTrain().getId();

        // 5. Load source and destination route stops.
        RouteStop source = routeStopRepository.findById(
                request.getSourceRouteStopId()
        ).orElseThrow(() ->
                new IllegalArgumentException("Source station not found")
        );

        RouteStop destination = routeStopRepository.findById(
                request.getDestinationRouteStopId()
        ).orElseThrow(() ->
                new IllegalArgumentException("Destination station not found")
        );

        validateRoute(trainId, source, destination);

        // 6. Validate that each passenger has a unique seat selection.
        Set<Long> selectedSeatIds = new HashSet<>();

        for (PassengerRequest passenger : request.getPassengers()) {

            if (passenger == null || passenger.getSeatId() == null) {
                throw new IllegalArgumentException(
                        "Every passenger must have a selected seat"
                );
            }

            if (!selectedSeatIds.add(passenger.getSeatId())) {
                throw new IllegalArgumentException(
                        "The same seat cannot be selected more than once"
                );
            }
        }

        // 7. Prepare the booking.
        Booking booking = new Booking();

        booking.setPnr(generatePnr());
        booking.setUser(user);
        booking.setTrainRun(trainRun);
        booking.setSourceRouteStop(source);
        booking.setDestinationRouteStop(destination);
        booking.setBookingStatus(BookingStatus.PENDING_PAYMENT);
        booking.setCurrency("INR");
        booking.setTotalFare(BigDecimal.ZERO);

        // 8. Save the booking to obtain its database ID.
        booking = bookingRepository.save(booking);

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt =
                now.plusMinutes(HOLD_DURATION_MINUTES);

        BigDecimal totalFare = BigDecimal.ZERO;

        // 9. Process each passenger.
        for (PassengerRequest passengerRequest : request.getPassengers()) {

            validatePassenger(passengerRequest);

            // Load the selected seat.
            Seat seat = seatRepository.findById(
                    passengerRequest.getSeatId()
            ).orElseThrow(() ->
                    new IllegalArgumentException(
                            "Selected seat not found: "
                                    + passengerRequest.getSeatId()
                    )
            );

            Coach coach = seat.getCoach();

            // Validate seat and coach status.
            if (!"ACTIVE".equalsIgnoreCase(seat.getStatus())
                    || !"ACTIVE".equalsIgnoreCase(coach.getStatus())) {
                throw new IllegalStateException(
                        "Selected seat or coach is inactive"
                );
            }

            // Ensure that the selected seat belongs to this train.
            if (!trainId.equals(coach.getTrain().getId())) {
                throw new IllegalArgumentException(
                        "Selected seat does not belong to this train"
                );
            }

            // 10. Check segment-based seat availability.
            long conflicts =
                    seatAssignmentRepository.countOverlappingAssignments(
                            trainRun.getId(),
                            seat.getId(),
                            source.getStopSequence(),
                            destination.getStopSequence(),
                            now,
                            SeatAssignmentStatus.CONFIRMED,
                            SeatAssignmentStatus.HELD
                    );

            if (conflicts > 0) {
                throw new IllegalStateException(
                        "Seat " + seat.getSeatNumber()
                                + " is unavailable for the selected journey"
                );
            }

            // 11. Calculate the passenger fare.
            BigDecimal passengerFare =
                    fareCalculationService.calculateFare(
                            trainId,
                            coach.getClassType(),
                            trainRun.getJourneyDate(),
                            source,
                            destination
                    );

            totalFare = totalFare.add(passengerFare);

            // 12. Create the passenger record.
            BookingPassenger passenger = new BookingPassenger();

            passenger.setBooking(booking);
            passenger.setPassengerName(
                    passengerRequest.getPassengerName().trim()
            );
            passenger.setAgeAtBooking(passengerRequest.getAge());
            passenger.setGender(passengerRequest.getGender());
            passenger.setReservationStatus(
                    PassengerReservationStatus.PENDING
            );
            passenger.setFare(passengerFare);

            passenger = passengerRepository.save(passenger);

            // 13. Create a temporary seat assignment.
            SeatAssignment assignment = new SeatAssignment();

            assignment.setTrainRun(trainRun);
            assignment.setSeat(seat);
            assignment.setBookingPassenger(passenger);
            assignment.setFromRouteStop(source);
            assignment.setToRouteStop(destination);
            assignment.setStatus(SeatAssignmentStatus.HELD);
            assignment.setExpiresAt(expiresAt);

            seatAssignmentRepository.save(assignment);
        }

        // 14. Update the final booking fare.
        booking.setTotalFare(totalFare);
        bookingRepository.save(booking);

        // 15. Return the booking response.
        return new BookingResponse(
                booking.getId(),
                booking.getPnr(),
                booking.getBookingStatus().name(),
                booking.getTotalFare(),
                booking.getCurrency(),
                "Booking created. Complete payment before the seat hold expires."
        );
    }

    private void validateRequest(BookingRequest request) {

        if (request == null) {
            throw new IllegalArgumentException(
                    "Booking request cannot be null"
            );
        }

        if (request.getTrainRunId() == null
                || request.getSourceRouteStopId() == null
                || request.getDestinationRouteStopId() == null) {
            throw new IllegalArgumentException(
                    "Booking details cannot be null"
            );
        }

        List<PassengerRequest> passengers = request.getPassengers();

        if (passengers == null || passengers.isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one passenger is required"
            );
        }
    }

    private void validatePassenger(PassengerRequest passenger) {

        if (passenger.getPassengerName() == null
                || passenger.getPassengerName().trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Passenger name is required"
            );
        }

        if (passenger.getAge() == null || passenger.getAge() < 0) {
            throw new IllegalArgumentException(
                    "Passenger age must be zero or greater"
            );
        }

        if (passenger.getGender() == null) {
            throw new IllegalArgumentException(
                    "Passenger gender is required"
            );
        }
    }

    private void validateRoute(
            Long trainId,
            RouteStop source,
            RouteStop destination) {

        if (!trainId.equals(source.getTrain().getId())
                || !trainId.equals(destination.getTrain().getId())) {
            throw new IllegalArgumentException(
                    "Selected stations do not belong to this train"
            );
        }

        if (source.getStopSequence() == null
                || destination.getStopSequence() == null
                || source.getStopSequence()
                        >= destination.getStopSequence()) {
            throw new IllegalArgumentException(
                    "Destination must come after source"
            );
        }
    }

    private String generatePnr() {

        String pnr;

        do {
            pnr = "RR" + UUID.randomUUID()
                    .toString()
                    .replace("-", "")
                    .substring(0, 18)
                    .toUpperCase();

        } while (bookingRepository.existsByPnr(pnr));

        return pnr;
    }
}
