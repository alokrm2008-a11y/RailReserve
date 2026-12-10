
package com.railreserve.queue.service;

import com.railreserve.queue.entity.RacEntry;
import com.railreserve.queue.entity.WaitlistEntry;
import com.railreserve.queue.enums.QueueEntryStatus;
import com.railreserve.queue.repository.RacEntryRepository;
import com.railreserve.queue.repository.WaitlistEntryRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class QueueServiceTest {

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

    private static final Long TRAIN_RUN_ID = 1L;

    /*
     * Creates a temporary booking and passenger.
     *
     * Booking status: PENDING_PAYMENT
     * Passenger status: PENDING
     *
     * Test transaction rollback removes these records
     * after each test.
     */
    private Long createPendingPassenger() {

        String pnr = "RRQTEST" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 12)
                .toUpperCase();

        // Create booking
        jdbcTemplate.update("""
            INSERT INTO bookings (
                pnr,
                user_id,
                train_run_id,
                source_route_stop_id,
                destination_route_stop_id,
                booking_status,
                total_fare,
                currency
            )
            VALUES (?, 1, 1, 1, 2, 'PENDING_PAYMENT', ?, 'INR')
            """,
            pnr,
            new BigDecimal("190.00")
        );

        Long bookingId = jdbcTemplate.queryForObject(
                "SELECT LAST_INSERT_ID()",
                Long.class
        );

        // Create passenger
        jdbcTemplate.update("""
            INSERT INTO booking_passengers (
                booking_id,
                passenger_name,
                age_at_booking,
                gender,
                reservation_status,
                fare
            )
            VALUES (?, 'Queue Test Passenger', 21, 'NOT_SPECIFIED', 'PENDING', ?)
            """,
            bookingId,
            new BigDecimal("190.00")
        );

        return jdbcTemplate.queryForObject(
                "SELECT LAST_INSERT_ID()",
                Long.class
        );
    }

    /*
     * Returns active RAC entries in queue order.
     */
    private List<RacEntry> getActiveRacEntries() {

        return racEntryRepository
                .findByTrainRun_IdAndStatusOrderByPositionAsc(
                        TRAIN_RUN_ID,
                        QueueEntryStatus.ACTIVE
                );
    }

    /*
     * Returns active Waiting List entries in queue order.
     */
    private List<WaitlistEntry> getActiveWaitlistEntries() {

        return waitlistEntryRepository
                .findByTrainRun_IdAndStatusOrderByPositionAsc(
                        TRAIN_RUN_ID,
                        QueueEntryStatus.ACTIVE
                );
    }

    /*
     * TEST 1:
     * A pending passenger should be added to RAC.
     */
    @Test
    void shouldAddPendingPassengerToRac() {

        Long passengerId = createPendingPassenger();

        queueService.addToRac(TRAIN_RUN_ID, passengerId);

        // Synchronize Hibernate changes with the database.
        entityManager.flush();

        // Verify passenger status.
        String status = jdbcTemplate.queryForObject(
                """
                SELECT reservation_status
                FROM booking_passengers
                WHERE id = ?
                """,
                String.class,
                passengerId
        );

        assertEquals("RAC", status);

        // Verify RAC queue entry.
        assertTrue(
                getActiveRacEntries().stream()
                        .anyMatch(entry ->
                                entry.getBookingPassenger()
                                        .getId()
                                        .equals(passengerId)
                        ),
                "Passenger should have an active RAC entry"
        );

        System.out.println("RAC admission successful.");
    }

    /*
     * TEST 2:
     * The same passenger must not enter RAC twice.
     */
    @Test
    void shouldRejectDuplicateQueueAdmission() {

        Long passengerId = createPendingPassenger();

        queueService.addToRac(TRAIN_RUN_ID, passengerId);

        assertThrows(
                IllegalStateException.class,
                () -> queueService.addToRac(
                        TRAIN_RUN_ID,
                        passengerId
                )
        );

        System.out.println(
                "Duplicate RAC admission correctly rejected."
        );
    }

    /*
     * TEST 3:
     * RAC must not exceed its configured capacity of 20.
     *
     * Existing fixture:
     * 1 active RAC entry.
     *
     * Add 19 more passengers.
     */
    @Test
    void shouldRejectRacAdmissionWhenCapacityIsFull() {

        for (int i = 0; i < 19; i++) {

            Long passengerId = createPendingPassenger();

            queueService.addToRac(
                    TRAIN_RUN_ID,
                    passengerId
            );
        }

        entityManager.flush();

        assertEquals(
                20,
                getActiveRacEntries().size(),
                "RAC should contain exactly 20 active entries"
        );

        // Attempt to add passenger number 21.
        Long extraPassengerId = createPendingPassenger();

        assertThrows(
                IllegalStateException.class,
                () -> queueService.addToRac(
                        TRAIN_RUN_ID,
                        extraPassengerId
                )
        );

        System.out.println(
                "RAC capacity limit correctly enforced."
        );
    }

    /*
     * TEST 4:
     * Waiting List admission is allowed only when RAC is full.
     */
    @Test
    void shouldAllowWaitlistAdmissionOnlyAfterRacIsFull() {

        // Step 1: Create a passenger for early WL admission.
        Long earlyWaitlistPassenger = createPendingPassenger();

        // RAC currently has only one active entry.
        // WL admission should be rejected.
        assertThrows(
                IllegalStateException.class,
                () -> queueService.addToWaitlist(
                        TRAIN_RUN_ID,
                        earlyWaitlistPassenger
                )
        );

        // Step 2: Fill RAC.
        // Existing RAC = 1.
        // Add 19 more passengers.
        for (int i = 0; i < 19; i++) {

            Long passengerId = createPendingPassenger();

            queueService.addToRac(
                    TRAIN_RUN_ID,
                    passengerId
            );
        }

        entityManager.flush();

        assertEquals(
                20,
                getActiveRacEntries().size(),
                "RAC must be full before WL admission"
        );

        // Step 3: Create a new passenger for Waiting List.
        Long waitlistPassenger = createPendingPassenger();

        queueService.addToWaitlist(
                TRAIN_RUN_ID,
                waitlistPassenger
        );

        // Flush Hibernate changes before JDBC verification.
        entityManager.flush();

        // Step 4: Verify passenger status.
        String status = jdbcTemplate.queryForObject(
                """
                SELECT reservation_status
                FROM booking_passengers
                WHERE id = ?
                """,
                String.class,
                waitlistPassenger
        );

        assertEquals("WAITING", status);

        // Step 5: Verify active Waiting List entry.
        assertTrue(
                getActiveWaitlistEntries().stream()
                        .anyMatch(entry ->
                                entry.getBookingPassenger()
                                        .getId()
                                        .equals(waitlistPassenger)
                        ),
                "Passenger should have an active Waiting List entry"
        );

        System.out.println(
                "Waiting List admission successful."
        );
    }
}
