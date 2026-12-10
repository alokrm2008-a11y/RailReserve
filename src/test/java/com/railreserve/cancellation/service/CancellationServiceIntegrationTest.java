
package com.railreserve.cancellation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.cancellation.dto.CancellationRequest;
import com.railreserve.cancellation.dto.CancellationResponse;

@SpringBootTest
@Transactional
class CancellationServiceIntegrationTest {

    private static final BigDecimal FARE =
            new BigDecimal("190.00");

    private static final String TEST_PASSWORD_HASH =
            "integration-test-password-hash";

    @Autowired
    private CancellationService cancellationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldCancelConfirmedSleeperPassengerAndCreateRefundRequest() {

        // =========================================
        // 1. ARRANGE - Create isolated test records
        // =========================================

        String suffix = UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 8)
                .toUpperCase();

        String email = "cancel-" + suffix + "@example.com";
        String phone = "9" + suffix + "12345";
        String trainNumber = "T" + suffix;
        String stationCode1 = "A" + suffix;
        String stationCode2 = "B" + suffix;
        String pnr = "TEST" + suffix;

        Long userId = insertAndGetId(
                """
                INSERT INTO users
                    (full_name, email, phone, password_hash, role, status)
                VALUES (?, ?, ?, ?, 'USER', 'ACTIVE')
                """,
                "Cancellation Integration Test",
                email,
                phone,
                TEST_PASSWORD_HASH
        );

        Long station1Id = insertAndGetId(
                """
                INSERT INTO stations
                    (station_code, station_name, city, state, status)
                VALUES (?, ?, ?, ?, 'ACTIVE')
                """,
                stationCode1,
                "Test Origin " + suffix,
                "Test City",
                "Test State"
        );

        Long station2Id = insertAndGetId(
                """
                INSERT INTO stations
                    (station_code, station_name, city, state, status)
                VALUES (?, ?, ?, ?, 'ACTIVE')
                """,
                stationCode2,
                "Test Destination " + suffix,
                "Test City",
                "Test State"
        );

        Long trainId = insertAndGetId(
                """
                INSERT INTO trains
                    (train_number, train_name, train_type, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """,
                trainNumber,
                "Cancellation Test Train " + suffix,
                "EXPRESS"
        );

        Long coachId = insertAndGetId(
                """
                INSERT INTO coaches
                    (train_id, coach_number, class_type,
                     seat_capacity, status)
                VALUES (?, 'S1', 'SL', 1, 'ACTIVE')
                """,
                trainId
        );

        Long seatId = insertAndGetId(
                """
                INSERT INTO seats
                    (coach_id, seat_number, berth_type, status)
                VALUES (?, '1', 'LOWER', 'ACTIVE')
                """,
                coachId
        );

        Long sourceStopId = insertAndGetId(
                """
                INSERT INTO route_stops
                    (train_id, station_id, stop_sequence,
                     departure_time, day_offset,
                     distance_from_origin_km)
                VALUES (?, ?, 1, '08:00:00', 0, 0.00)
                """,
                trainId,
                station1Id
        );

        Long destinationStopId = insertAndGetId(
                """
                INSERT INTO route_stops
                    (train_id, station_id, stop_sequence,
                     arrival_time, day_offset,
                     distance_from_origin_km)
                VALUES (?, ?, 2, '12:00:00', 0, 250.00)
                """,
                trainId,
                station2Id
        );

        LocalDate journeyDate = LocalDate.now().plusDays(10);

        Long trainRunId = insertAndGetId(
                """
                INSERT INTO train_runs
                    (train_id, journey_date, status)
                VALUES (?, ?, 'OPEN')
                """,
                trainId,
                journeyDate
        );

        jdbcTemplate.update(
                """
                INSERT INTO run_inventory_control
                    (train_run_id, version, last_queue_sequence)
                VALUES (?, 0, 0)
                """,
                trainRunId
        );

        Long bookingId = insertAndGetId(
                """
                INSERT INTO bookings
                    (pnr, user_id, train_run_id,
                     source_route_stop_id, destination_route_stop_id,
                     booking_status, total_fare, currency)
                VALUES (?, ?, ?, ?, ?, 'CONFIRMED', ?, 'INR')
                """,
                pnr,
                userId,
                trainRunId,
                sourceStopId,
                destinationStopId,
                FARE
        );

        Long passengerId = insertAndGetId(
                """
                INSERT INTO booking_passengers
                    (booking_id, passenger_name, age_at_booking,
                     gender, reservation_status, fare)
                VALUES (?, ?, 25, 'NOT_SPECIFIED', 'CONFIRMED', ?)
                """,
                bookingId,
                "Test Passenger " + suffix,
                FARE
        );

        Long assignmentId = insertAndGetId(
                """
                INSERT INTO seat_assignments
                    (train_run_id, seat_id, booking_passenger_id,
                     from_route_stop_id, to_route_stop_id,
                     status, expires_at)
                VALUES (?, ?, ?, ?, ?, 'CONFIRMED', NULL)
                """,
                trainRunId,
                seatId,
                passengerId,
                sourceStopId,
                destinationStopId
        );

        Long paymentId = insertAndGetId(
                """
                INSERT INTO payments
                    (booking_id, amount, currency, payment_method,
                     payment_status, transaction_reference, completed_at)
                VALUES (?, ?, 'INR', 'MOCK', 'SUCCESS', ?, CURRENT_TIMESTAMP(6))
                """,
                bookingId,
                FARE,
                "TEST-PAY-" + suffix
        );

        Authentication authentication =
                new UsernamePasswordAuthenticationToken(
                        email,
                        null
                );

        CancellationRequest request = new CancellationRequest();
        request.setReason("Integration test cancellation");

        // =========================================
        // 2. ACT
        // =========================================

        CancellationResponse response =
                cancellationService.cancelPassenger(
                        bookingId,
                        passengerId,
                        request,
                        authentication
                );

        entityManager.flush();
        entityManager.clear();

        // =========================================
        // 3. ASSERT RESPONSE AND POLICY
        // =========================================

        assertNotNull(response);

        assertEquals(bookingId, response.bookingId());
        assertEquals(passengerId, response.passengerId());

        assertEquals(
                "CANCELLED",
                response.reservationStatus()
        );

        assertEquals(
                0,
                FARE.compareTo(response.originalFare()),
                "Original fare should be ₹190.00"
        );

        assertEquals(
                0,
                new BigDecimal("120.00")
                        .compareTo(response.cancellationCharge()),
                "Sleeper cancellation charge should be ₹120.00"
        );

        assertEquals(
                0,
                new BigDecimal("70.00")
                        .compareTo(response.refundAmount()),
                "Refund amount should be ₹70.00"
        );

        assertNotNull(response.cancellationId());
        assertNotNull(response.cancellationReference());

        assertEquals(
                "INITIATED",
                response.cancellationStatus()
        );

        assertNotNull(response.refundId());
        assertNotNull(response.refundReference());

        assertEquals(
                "INITIATED",
                response.refundStatus()
        );

        // =========================================
        // 4. ASSERT DATABASE STATE
        // =========================================

        assertEquals(
                "CANCELLED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT reservation_status
                        FROM booking_passengers
                        WHERE id = ?
                        """,
                        String.class,
                        passengerId
                )
        );

        assertEquals(
                "CANCELLED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT booking_status
                        FROM bookings
                        WHERE id = ?
                        """,
                        String.class,
                        bookingId
                )
        );

        assertEquals(
                "CANCELLED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM seat_assignments
                        WHERE id = ?
                        """,
                        String.class,
                        assignmentId
                )
        );

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM cancellations
                        WHERE id = ?
                          AND booking_passenger_id = ?
                          AND refund_amount = 70.00
                          AND status = 'INITIATED'
                        """,
                        Integer.class,
                        response.cancellationId(),
                        passengerId
                )
        );

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM refunds
                        WHERE id = ?
                          AND cancellation_id = ?
                          AND payment_id = ?
                          AND refund_amount = 70.00
                          AND refund_status = 'INITIATED'
                        """,
                        Integer.class,
                        response.refundId(),
                        response.cancellationId(),
                        paymentId
                )
        );

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM refund_attempts
                        WHERE refund_id = ?
                          AND attempt_number = 1
                          AND attempt_status = 'INITIATED'
                        """,
                        Integer.class,
                        response.refundId()
                )
        );
    }

    private Long insertAndGetId(
            String sql,
            Object... parameters) {

        KeyHolder keyHolder = new GeneratedKeyHolder();

        jdbcTemplate.update(connection -> {
            PreparedStatement statement =
                    connection.prepareStatement(
                            sql,
                            Statement.RETURN_GENERATED_KEYS
                    );

            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }

            return statement;
        }, keyHolder);

        Number key = keyHolder.getKey();

        assertNotNull(key, "Insert should return a generated primary key");

        return key.longValue();
    }
}
