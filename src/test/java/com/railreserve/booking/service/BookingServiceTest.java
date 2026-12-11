
package com.railreserve.booking.service;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.booking.dto.BookingRequest;
import com.railreserve.booking.dto.BookingResponse;
import com.railreserve.booking.dto.PassengerRequest;
import com.railreserve.booking.entity.Booking;
import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.booking.enums.PassengerGender;
import com.railreserve.booking.repository.BookingPassengerRepository;
import com.railreserve.booking.repository.BookingRepository;
import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.repository.SeatAssignmentRepository;
import com.railreserve.train.repository.SeatRepository;

import jakarta.persistence.EntityManager;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Transactional
class BookingServiceTest {

    private static final String TEST_USER_EMAIL =
            "railreserve.test@example.com";

    private static final Long TEST_TRAIN_ID = 1L;
    private static final Long TEST_TRAIN_RUN_ID = 1L;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private BookingPassengerRepository bookingPassengerRepository;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private SeatAssignmentRepository seatAssignmentRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private PassengerRequest createPassenger(
            String name,
            int age,
            PassengerGender gender,
            Long seatId) {

        PassengerRequest passenger = new PassengerRequest();

        passenger.setPassengerName(name);
        passenger.setAge(age);
        passenger.setGender(gender);
        passenger.setSeatId(seatId);

        return passenger;
    }

    private BookingRequest createRequest(
            Long sourceStopId,
            Long destinationStopId,
            List<PassengerRequest> passengers) {

        BookingRequest request = new BookingRequest();

        request.setTrainRunId(TEST_TRAIN_RUN_ID);
        request.setSourceRouteStopId(sourceStopId);
        request.setDestinationRouteStopId(destinationStopId);
        request.setPassengers(passengers);

        return request;
    }

    /*
     * Creates a dedicated coach and seat for booking tests.
     */
    private Long createDedicatedTestSeat() {

        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);

        return transactionTemplate.execute(transactionStatus -> {

            String coachNumber = "T" + UUID.randomUUID()
                    .toString()
                    .replace("-", "")
                    .substring(0, 8);

            entityManager.createNativeQuery("""
                    INSERT INTO coaches
                        (train_id, coach_number, class_type,
                         seat_capacity, status)
                    VALUES
                        (:trainId, :coachNumber, 'SL', 1, 'ACTIVE')
                    """)
                    .setParameter("trainId", TEST_TRAIN_ID)
                    .setParameter("coachNumber", coachNumber)
                    .executeUpdate();

            Number coachId = (Number) entityManager
                    .createNativeQuery("SELECT LAST_INSERT_ID()")
                    .getSingleResult();

            entityManager.createNativeQuery("""
                    INSERT INTO seats
                        (coach_id, seat_number, status)
                    VALUES
                        (:coachId, '1', 'ACTIVE')
                    """)
                    .setParameter("coachId", coachId.longValue())
                    .executeUpdate();

            Number seatId = (Number) entityManager
                    .createNativeQuery("SELECT LAST_INSERT_ID()")
                    .getSingleResult();

            System.out.println(
                    "Dedicated test coach created: " + coachId
            );

            System.out.println(
                    "Dedicated test seat created: " + seatId
            );

            return seatId.longValue();
        });
    }

    /*
     * Removes only the dedicated seat and coach created by
     * createDedicatedTestSeat().
     */
    private void cleanupDedicatedTestSeat(Long seatId) {

        if (seatId == null) {
            return;
        }

        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);

        transactionTemplate.executeWithoutResult(transactionStatus -> {

            Number coachId = (Number) entityManager
                    .createNativeQuery("""
                            SELECT coach_id
                            FROM seats
                            WHERE id = :seatId
                            """)
                    .setParameter("seatId", seatId)
                    .getSingleResult();

            entityManager.createNativeQuery("""
                    DELETE FROM seats
                    WHERE id = :seatId
                    """)
                    .setParameter("seatId", seatId)
                    .executeUpdate();

            entityManager.createNativeQuery("""
                    DELETE FROM coaches
                    WHERE id = :coachId
                    """)
                    .setParameter("coachId", coachId.longValue())
                    .executeUpdate();

            System.out.println(
                    "Dedicated test seat and coach cleaned up."
            );
        });
    }

    /*
     * Deletes only records belonging to the booking created
     * by the concurrency test.
     *
     * Deletion order:
     * seat_assignments -> booking_passengers -> bookings.
     */
    private void cleanupTestBooking(Long bookingId) {

        if (bookingId == null) {
            return;
        }

        List<BookingPassenger> passengers =
                bookingPassengerRepository.findByBooking_Id(bookingId);

        List<SeatAssignment> assignments = new ArrayList<>();

        for (BookingPassenger passenger : passengers) {

            assignments.addAll(
                    seatAssignmentRepository
                            .findByBookingPassenger_Id(passenger.getId())
            );
        }

        if (!assignments.isEmpty()) {
            seatAssignmentRepository.deleteAll(assignments);
        }

        if (!passengers.isEmpty()) {
            bookingPassengerRepository.deleteAll(passengers);
        }

        bookingRepository.deleteById(bookingId);
    }

    /*
     * Uses the authenticated test user's email as the booking owner.
     * The request itself does not supply a user ID.
     */
    private BookingResponse createBookingAsTestUser(
            BookingRequest request) {

        return bookingService.createBooking(
                request,
                TEST_USER_EMAIL
        );
    }

    @Test
    void shouldCreateBookingSuccessfully() {

        Long availableSeatId = createDedicatedTestSeat();

        PassengerRequest passenger = createPassenger(
                "Test Passenger Success",
                22,
                PassengerGender.MALE,
                availableSeatId
        );

        BookingRequest request = createRequest(
                1L,
                2L,
                List.of(passenger)
        );

        BookingResponse response =
                createBookingAsTestUser(request);

        assertNotNull(response);
        assertNotNull(response.getBookingId());
        assertNotNull(response.getPnr());

        assertEquals(
                "PENDING_PAYMENT",
                response.getBookingStatus()
        );

        assertEquals("INR", response.getCurrency());

        assertTrue(
                response.getTotalFare().compareTo(BigDecimal.ZERO) > 0
        );

        Booking savedBooking = bookingRepository
                .findByPnr(response.getPnr())
                .orElseThrow();

        assertEquals(
                response.getBookingId(),
                savedBooking.getId()
        );

        long passengerCount =
                bookingPassengerRepository.countByBooking_Id(
                        savedBooking.getId()
                );

        assertEquals(1, passengerCount);

        System.out.println("===== SUCCESSFUL BOOKING TEST =====");
        System.out.println("Booking ID: " + response.getBookingId());
        System.out.println("PNR: " + response.getPnr());
        System.out.println("Selected Seat ID: " + availableSeatId);
        System.out.println("Status: " + response.getBookingStatus());
        System.out.println("Fare: " + response.getTotalFare());
    }

    @Test
    void shouldRejectOccupiedSeat() {

        PassengerRequest passenger = createPassenger(
                "Test Occupied Passenger",
                25,
                PassengerGender.MALE,
                1L
        );

        BookingRequest request = createRequest(
                1L,
                2L,
                List.of(passenger)
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> createBookingAsTestUser(request)
        );

        assertTrue(
                exception.getMessage().contains("unavailable")
        );

        System.out.println("===== OCCUPIED SEAT TEST =====");
        System.out.println("Correctly rejected occupied seat.");
    }

    @Test
    void shouldAllowBookingSameSeatForAdjacentSegment() {

        PassengerRequest passenger = createPassenger(
                "Test Adjacent Passenger",
                23,
                PassengerGender.MALE,
                1L
        );

        BookingRequest request = createRequest(
                2L,
                3L,
                List.of(passenger)
        );

        BookingResponse response =
                createBookingAsTestUser(request);

        assertNotNull(response);
        assertNotNull(response.getBookingId());

        assertEquals(
                "PENDING_PAYMENT",
                response.getBookingStatus()
        );

        System.out.println("===== ADJACENT SEGMENT TEST =====");
        System.out.println("Booking ID: " + response.getBookingId());
        System.out.println("Adjacent segment booking allowed.");
    }

    @Test
    void shouldRejectDuplicateSeatSelection() {

        PassengerRequest passenger1 = createPassenger(
                "Test Passenger One",
                22,
                PassengerGender.MALE,
                2L
        );

        PassengerRequest passenger2 = createPassenger(
                "Test Passenger Two",
                24,
                PassengerGender.FEMALE,
                2L
        );

        BookingRequest request = createRequest(
                1L,
                2L,
                List.of(passenger1, passenger2)
        );

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> createBookingAsTestUser(request)
        );

        assertTrue(
                exception.getMessage().contains("more than once")
        );

        System.out.println("===== DUPLICATE SEAT TEST =====");
        System.out.println("Correctly rejected duplicate seat selection.");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldPreventConcurrentBookingOfSameSeat() throws Exception {

        int numberOfRequests = 2;

        // Create and commit a dedicated seat before starting workers.
        Long testSeatId = createDedicatedTestSeat();

        System.out.println("===== CONCURRENCY TEST SETUP =====");
        System.out.println("Selected test seat ID: " + testSeatId);

        ExecutorService executor =
                Executors.newFixedThreadPool(numberOfRequests);

        CountDownLatch readyLatch =
                new CountDownLatch(numberOfRequests);

        CountDownLatch startLatch =
                new CountDownLatch(1);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);
        AtomicInteger unexpectedFailureCount = new AtomicInteger(0);

        // Track every successful booking, not just the last one.
        ConcurrentLinkedQueue<Long> successfulBookingIds =
                new ConcurrentLinkedQueue<>();

        List<Future<?>> futures = new ArrayList<>();

        boolean workersTerminated = false;

        try {

            for (int i = 0; i < numberOfRequests; i++) {

                final int requestNumber = i + 1;

                Future<?> future = executor.submit(() -> {

                    try {

                        readyLatch.countDown();

                        if (!startLatch.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timed out waiting for concurrent test start."
                            );
                        }

                        PassengerRequest passenger = createPassenger(
                                "Concurrent Passenger " + requestNumber,
                                22,
                                PassengerGender.MALE,
                                testSeatId
                        );

                        BookingRequest request = createRequest(
                                1L,
                                2L,
                                List.of(passenger)
                        );

                        BookingResponse response =
                                createBookingAsTestUser(request);

                        successfulBookingIds.add(
                                response.getBookingId()
                        );

                        successCount.incrementAndGet();

                        System.out.println(
                                "REQUEST " + requestNumber + " SUCCESSFUL"
                        );

                    } catch (IllegalStateException exception) {

                        System.err.println(
                                "REQUEST " + requestNumber
                                        + " REJECTED: "
                                        + exception.getMessage()
                        );

                        if (exception.getMessage() != null
                                && exception.getMessage().contains("unavailable")) {

                            rejectedCount.incrementAndGet();

                        } else {

                            unexpectedFailureCount.incrementAndGet();

                            throw new RuntimeException(
                                    "Unexpected IllegalStateException in request "
                                            + requestNumber,
                                    exception
                            );
                        }

                    } catch (Exception exception) {

                        unexpectedFailureCount.incrementAndGet();

                        System.err.println(
                                "REQUEST " + requestNumber + " FAILED:"
                        );

                        exception.printStackTrace();

                        throw new RuntimeException(exception);
                    }
                });

                futures.add(future);
            }

            assertTrue(
                    readyLatch.await(10, TimeUnit.SECONDS),
                    "Worker threads did not become ready in time."
            );

            // Release both requests at approximately the same time.
            startLatch.countDown();

            // Wait for both requests and propagate worker exceptions.
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }

            System.out.println("===== CONCURRENCY DIAGNOSTICS =====");
            System.out.println("Selected Seat: " + testSeatId);
            System.out.println("Total Requests: " + numberOfRequests);
            System.out.println("Successful Bookings: " + successCount.get());
            System.out.println("Rejected Requests: " + rejectedCount.get());

            System.out.println(
                    "Unexpected Failures: " + unexpectedFailureCount.get()
            );

            assertEquals(
                    1,
                    successCount.get(),
                    "Exactly one request should successfully book the seat."
            );

            assertEquals(
                    1,
                    rejectedCount.get(),
                    "Exactly one request should be rejected."
            );

            assertEquals(
                    0,
                    unexpectedFailureCount.get(),
                    "There should be no unexpected failures."
            );

            assertEquals(
                    1,
                    successfulBookingIds.size(),
                    "Exactly one successful booking ID should be captured."
            );

            System.out.println("Concurrency protection working.");

        } finally {

            // Always release waiting workers.
            startLatch.countDown();

            executor.shutdownNow();

            workersTerminated =
                    executor.awaitTermination(30, TimeUnit.SECONDS);

            if (!workersTerminated) {

                System.err.println(
                        "WARNING: Worker threads did not terminate. "
                                + "Test booking and inventory cleanup were skipped."
                );
            }

            // Clean up only after every worker has stopped.
            if (workersTerminated) {

                for (Long bookingId : successfulBookingIds) {

                    cleanupTestBooking(bookingId);

                    System.out.println(
                            "Cleaned up test booking ID: " + bookingId
                    );
                }

                cleanupDedicatedTestSeat(testSeatId);
            }
        }
    }
}
