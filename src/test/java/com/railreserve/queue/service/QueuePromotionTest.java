
package com.railreserve.queue.service;

import java.util.List;
import java.util.Optional;

import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.enums.PassengerReservationStatus;
import com.railreserve.booking.repository.BookingPassengerRepository;
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.repository.SeatAssignmentRepository;
import com.railreserve.queue.entity.RacEntry;
import com.railreserve.queue.entity.WaitlistEntry;
import com.railreserve.queue.enums.QueueEntryStatus;
import com.railreserve.queue.repository.RacEntryRepository;
import com.railreserve.queue.repository.WaitlistEntryRepository;
import com.railreserve.train.entity.TrainRun;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class QueuePromotionTest {

    private static final Long TRAIN_RUN_ID = 1L;

    @Autowired
    private QueueService queueService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private RacEntryRepository racEntryRepository;

    @Autowired
    private WaitlistEntryRepository waitlistEntryRepository;

    @Autowired
    private SeatAssignmentRepository seatAssignmentRepository;

    @Autowired
    private BookingPassengerRepository bookingPassengerRepository;


    // -------------------------------------------------
    // HELPER: GET FIRST ACTIVE RAC ENTRY
    // -------------------------------------------------

    private RacEntry getFirstActiveRacEntry() {

        List<RacEntry> entries =
                racEntryRepository.findActiveEntriesForUpdate(
                        TRAIN_RUN_ID,
                        QueueEntryStatus.ACTIVE
                );

        assertFalse(
                entries.isEmpty(),
                "Test requires at least one active RAC passenger"
        );

        return entries.get(0);
    }


    // -------------------------------------------------
    // HELPER: CREATE A RELEASED ASSIGNMENT
    // -------------------------------------------------

    private SeatAssignment createReleasedAssignment(Long passengerId) {

        // Read the passenger's actual journey.
        Long sourceStopId = jdbcTemplate.queryForObject(
                """
                SELECT b.source_route_stop_id
                FROM booking_passengers bp
                JOIN bookings b ON b.id = bp.booking_id
                WHERE bp.id = ?
                """,
                Long.class,
                passengerId
        );

        Long destinationStopId = jdbcTemplate.queryForObject(
                """
                SELECT b.destination_route_stop_id
                FROM booking_passengers bp
                JOIN bookings b ON b.id = bp.booking_id
                WHERE bp.id = ?
                """,
                Long.class,
                passengerId
        );

        Integer sourceSequence = jdbcTemplate.queryForObject(
                "SELECT stop_sequence FROM route_stops WHERE id = ?",
                Integer.class,
                sourceStopId
        );

        Integer destinationSequence = jdbcTemplate.queryForObject(
                "SELECT stop_sequence FROM route_stops WHERE id = ?",
                Integer.class,
                destinationStopId
        );

        // Find a seat that is free for this entire segment.
        Long seatId = jdbcTemplate.queryForObject(
                """
                SELECT s.id
                FROM seats s
                JOIN coaches c ON c.id = s.coach_id
                WHERE c.train_id = (
                    SELECT train_id
                    FROM train_runs
                    WHERE id = ?
                )
                AND s.status = 'ACTIVE'
                AND c.status = 'ACTIVE'
                AND NOT EXISTS (
                    SELECT 1
                    FROM seat_assignments sa
                    JOIN route_stops existing_from
                        ON existing_from.id = sa.from_route_stop_id
                    JOIN route_stops existing_to
                        ON existing_to.id = sa.to_route_stop_id
                    WHERE sa.train_run_id = ?
                      AND sa.seat_id = s.id
                      AND (
                          sa.status = 'CONFIRMED'
                          OR (
                              sa.status = 'HELD'
                              AND sa.expires_at > NOW(6)
                          )
                      )
                      AND existing_from.stop_sequence < ?
                      AND ? < existing_to.stop_sequence
                )
                ORDER BY s.id
                LIMIT 1
                """,
                Long.class,
                TRAIN_RUN_ID,
                TRAIN_RUN_ID,
                destinationSequence,
                sourceSequence
        );

        // Create a historical cancelled assignment.
        jdbcTemplate.update(
                """
                INSERT INTO seat_assignments (
                    train_run_id,
                    seat_id,
                    booking_passenger_id,
                    from_route_stop_id,
                    to_route_stop_id,
                    status,
                    expires_at
                )
                VALUES (?, ?, ?, ?, ?, 'CANCELLED', NULL)
                """,
                TRAIN_RUN_ID,
                seatId,
                passengerId,
                sourceStopId,
                destinationStopId
        );

        Long assignmentId = jdbcTemplate.queryForObject(
                "SELECT LAST_INSERT_ID()",
                Long.class
        );

        entityManager.flush();
        entityManager.clear();

        return seatAssignmentRepository.findById(assignmentId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Released assignment was not created"
                        )
                );
    }


    // -------------------------------------------------
    // HELPER: CREATE A TEST WAITLIST ENTRY
    // -------------------------------------------------

    private WaitlistEntry createActiveWaitlistFixture() {

        // Find a PENDING passenger who is not already
        // in an active RAC or Waiting List entry.
        List<Long> eligiblePassengerIds = jdbcTemplate.query(
                """
                SELECT bp.id
                FROM booking_passengers bp
                JOIN bookings b ON b.id = bp.booking_id
                WHERE b.train_run_id = ?
                  AND bp.reservation_status = 'PENDING'
                  AND NOT EXISTS (
                      SELECT 1
                      FROM rac_entries r
                      WHERE r.booking_passenger_id = bp.id
                        AND r.status = 'ACTIVE'
                  )
                  AND NOT EXISTS (
                      SELECT 1
                      FROM waitlist_entries w
                      WHERE w.booking_passenger_id = bp.id
                        AND w.status = 'ACTIVE'
                  )
                ORDER BY bp.id
                LIMIT 1
                """,
                (rs, rowNum) -> rs.getLong("id"),
                TRAIN_RUN_ID
        );

        if (eligiblePassengerIds.isEmpty()) {
            throw new AssertionError(
                    "No eligible passenger available for waitlist fixture"
            );
        }

        Long passengerId = eligiblePassengerIds.get(0);

        BookingPassenger passenger = bookingPassengerRepository
                .findById(passengerId)
                .orElseThrow(() ->
                        new AssertionError(
                                "Test passenger not found: " + passengerId
                        )
                );

        // Create the test waitlist entry.
        WaitlistEntry entry = new WaitlistEntry();

        entry.setTrainRun(
                entityManager.getReference(
                        TrainRun.class,
                        TRAIN_RUN_ID
                )
        );

        entry.setBookingPassenger(passenger);

        Long nextPosition =
                waitlistEntryRepository.findMaximumPosition(TRAIN_RUN_ID) + 1;

        entry.setPosition(nextPosition);
        entry.setStatus(QueueEntryStatus.ACTIVE);

        // Update passenger reservation status.
        passenger.setReservationStatus(
                PassengerReservationStatus.WAITING
        );

        bookingPassengerRepository.save(passenger);

        return waitlistEntryRepository.saveAndFlush(entry);
    }


    // -------------------------------------------------
    // TEST 1:
    // RAC PASSENGER GETS THE RELEASED SEAT
    // -------------------------------------------------

    @Test
    void shouldPromoteRacPassengerToConfirmed() {

        RacEntry firstRacEntry = getFirstActiveRacEntry();

        Long passengerId =
                firstRacEntry.getBookingPassenger().getId();

        SeatAssignment releasedAssignment =
                createReleasedAssignment(passengerId);

        Optional<BookingPassenger> result =
                queueService.promoteAfterSeatRelease(
                        TRAIN_RUN_ID,
                        releasedAssignment
                );

        entityManager.flush();

        assertTrue(
                result.isPresent(),
                "A compatible RAC passenger should be promoted"
        );

        assertEquals(
                passengerId,
                result.get().getId()
        );

        String passengerStatus = jdbcTemplate.queryForObject(
                """
                SELECT reservation_status
                FROM booking_passengers
                WHERE id = ?
                """,
                String.class,
                passengerId
        );

        assertEquals("CONFIRMED", passengerStatus);

        String racStatus = jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM rac_entries
                WHERE id = ?
                """,
                String.class,
                firstRacEntry.getId()
        );

        assertEquals("PROMOTED", racStatus);

        Integer confirmedAssignments = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM seat_assignments
                WHERE train_run_id = ?
                  AND booking_passenger_id = ?
                  AND status = 'CONFIRMED'
                """,
                Integer.class,
                TRAIN_RUN_ID,
                passengerId
        );

        assertEquals(
                1,
                confirmedAssignments,
                "Passenger should have exactly one confirmed assignment"
        );

        System.out.println(
                "RAC passenger successfully promoted to CONFIRMED."
        );
    }


    // -------------------------------------------------
    // TEST 2:
    // FIRST WAITLIST PASSENGER MOVES INTO RAC
    // -------------------------------------------------

    @Test
    void shouldPromoteFirstWaitlistPassengerToRac() {

        RacEntry firstRacEntry = getFirstActiveRacEntry();

        Long racPassengerId =
                firstRacEntry.getBookingPassenger().getId();

        // Create a test-only active Waiting List passenger.
        WaitlistEntry firstWaitlistEntry =
                createActiveWaitlistFixture();

        assertNotNull(firstWaitlistEntry);

        Long waitlistPassengerId =
                firstWaitlistEntry.getBookingPassenger().getId();

        SeatAssignment releasedAssignment =
                createReleasedAssignment(racPassengerId);

        queueService.promoteAfterSeatRelease(
                TRAIN_RUN_ID,
                releasedAssignment
        );

        entityManager.flush();

        // The original Waiting List entry should be historical.
        String oldWaitlistStatus = jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM waitlist_entries
                WHERE id = ?
                """,
                String.class,
                firstWaitlistEntry.getId()
        );

        assertEquals("PROMOTED", oldWaitlistStatus);

        // The passenger should now have RAC status.
        String passengerStatus = jdbcTemplate.queryForObject(
                """
                SELECT reservation_status
                FROM booking_passengers
                WHERE id = ?
                """,
                String.class,
                waitlistPassengerId
        );

        assertEquals("RAC", passengerStatus);

        // Verify a new active RAC entry exists.
        Integer activeRacCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM rac_entries
                WHERE train_run_id = ?
                  AND booking_passenger_id = ?
                  AND status = 'ACTIVE'
                """,
                Integer.class,
                TRAIN_RUN_ID,
                waitlistPassengerId
        );

        assertEquals(
                1,
                activeRacCount,
                "Waiting List passenger should have one active RAC entry"
        );

        System.out.println(
                "First Waiting List passenger successfully moved to RAC."
        );
    }
}
