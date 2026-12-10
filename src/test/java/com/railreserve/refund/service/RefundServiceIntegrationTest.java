package com.railreserve.refund.service;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.cancellation.entity.Cancellation;
import com.railreserve.cancellation.entity.CancellationStatus;
import com.railreserve.payment.entity.Payment;
import com.railreserve.payment.entity.PaymentStatus;
import com.railreserve.refund.dto.RefundResponse;
import com.railreserve.refund.dto.RefundResultRequest;
import com.railreserve.refund.entity.Refund;
import com.railreserve.refund.entity.RefundAttempt;
import com.railreserve.refund.entity.RefundAttemptStatus;
import com.railreserve.refund.entity.RefundStatus;

@SpringBootTest(properties = "spring.flyway.enabled=false")
@Transactional
class RefundServiceIntegrationTest {

    private static final Long PASSENGER_ID = 1L;
    private static final Long PAYMENT_ID = 1L;

    private static final String EMAIL =
            "railreserve.test@example.com";

    @Autowired
    private RefundService refundService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Authentication authentication;

    private BookingPassenger passenger;

    private Payment payment;

    @BeforeEach
    void setUp() {

        authentication =
                new UsernamePasswordAuthenticationToken(
                        EMAIL,
                        null
                );

        passenger = entityManager.find(
                BookingPassenger.class,
                PASSENGER_ID
        );

        payment = entityManager.find(
                Payment.class,
                PAYMENT_ID
        );

        assertNotNull(
                passenger,
                "Seeded test passenger must exist."
        );

        assertNotNull(
                payment,
                "Seeded test payment must exist."
        );

        assertEquals(
                PaymentStatus.SUCCESS,
                payment.getPaymentStatus(),
                "Original payment must be successful."
        );

        assertEquals(
                EMAIL,
                passenger.getBooking().getUser().getEmail(),
                "Passenger must belong to the test user."
        );
    }

    private Refund createRefund() {

        String uniqueId = UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();

        Cancellation cancellation = new Cancellation();

        cancellation.setBookingPassenger(passenger);
        cancellation.setCancellationReference(
                "CAN-IT-" + uniqueId
        );
        cancellation.setReason("INTEGRATION_TEST");
        cancellation.setRefundAmount(
                new BigDecimal("100.00")
        );
        cancellation.setStatus(
                CancellationStatus.INITIATED
        );

        entityManager.persist(cancellation);
        entityManager.flush();

        Refund refund = new Refund();

        refund.setCancellation(cancellation);
        refund.setPayment(payment);
        refund.setRefundAmount(
                new BigDecimal("100.00")
        );
        refund.setRefundReference(
                "RFD-IT-" + uniqueId
        );
        refund.setRefundStatus(
                RefundStatus.INITIATED
        );

        entityManager.persist(refund);
        entityManager.flush();

        RefundAttempt attempt = new RefundAttempt();

        attempt.setRefund(refund);
        attempt.setAttemptNumber(1);
        attempt.setIdempotencyKey(
                "IDEMPOTENCY-IT-" + uniqueId
        );
        attempt.setAttemptStatus(
                RefundAttemptStatus.INITIATED
        );
        attempt.setRequestedAt(
                java.time.LocalDateTime.now()
        );

        entityManager.persist(attempt);
        entityManager.flush();

        return refund;
    }

    private Long attemptIdFor(Refund refund) {

        return entityManager.createQuery(
                        "select a.id from RefundAttempt a " +
                                "where a.refund.id = :refundId " +
                                "order by a.attemptNumber desc",
                        Long.class
                )
                .setParameter("refundId", refund.getId())
                .setMaxResults(1)
                .getSingleResult();
    }

    private RefundResultRequest createRequest(
            boolean success,
            String refundReference
    ) {

        RefundResultRequest request =
                new RefundResultRequest();

        request.setSuccess(success);
        request.setRefundReference(refundReference);

        return request;
    }

    // TEST 1:
    // Successful refund must persist SUCCESS and COMPLETED.

    @Test
    void shouldPersistSuccessfulRefundAndCancellation() {

        Refund refund = createRefund();

        RefundResponse response =
                refundService.processMockRefundAttemptResult(
                        refund.getId(),
                        attemptIdFor(refund),
                        createRequest(
                                true,
                                refund.getRefundReference()
                        ),
                        authentication
                );

        entityManager.flush();

        assertEquals(
                "SUCCESS",
                response.getRefundStatus()
        );

        assertEquals(
                "COMPLETED",
                response.getCancellationStatus()
        );

        assertNotNull(response.getCompletedAt());

        String refundStatus = jdbcTemplate.queryForObject(
                """
                SELECT refund_status
                FROM refunds
                WHERE id = ?
                """,
                String.class,
                refund.getId()
        );

        String cancellationStatus =
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM cancellations
                        WHERE id = ?
                        """,
                        String.class,
                        refund.getCancellation().getId()
                );

        assertEquals("SUCCESS", refundStatus);
        assertEquals("COMPLETED", cancellationStatus);
    }

    // TEST 2:
    // Failed refund must persist FAILED on both records.

    @Test
    void shouldPersistFailedRefundAndCancellation() {

        Refund refund = createRefund();

        RefundResponse response =
                refundService.processMockRefundAttemptResult(
                        refund.getId(),
                        attemptIdFor(refund),
                        createRequest(
                                false,
                                refund.getRefundReference()
                        ),
                        authentication
                );

        entityManager.flush();

        assertEquals(
                "FAILED",
                response.getRefundStatus()
        );

        assertEquals(
                "FAILED",
                response.getCancellationStatus()
        );

        String refundStatus = jdbcTemplate.queryForObject(
                """
                SELECT refund_status
                FROM refunds
                WHERE id = ?
                """,
                String.class,
                refund.getId()
        );

        String cancellationStatus =
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM cancellations
                        WHERE id = ?
                        """,
                        String.class,
                        refund.getCancellation().getId()
                );

        assertEquals("FAILED", refundStatus);
        assertEquals("FAILED", cancellationStatus);
    }

    // TEST 3:
    // Duplicate successful callback must not change final state.

    @Test
    void shouldHandleDuplicateSuccessfulCallbackIdempotently() {

        Refund refund = createRefund();

        RefundResultRequest request = createRequest(
                true,
                refund.getRefundReference()
        );

        Long attemptId = attemptIdFor(refund);

        RefundResponse firstResponse =
                refundService.processMockRefundAttemptResult(
                        refund.getId(),
                        attemptId,
                        request,
                        authentication
                );

        entityManager.flush();

        RefundResponse duplicateResponse =
                refundService.processMockRefundAttemptResult(
                        refund.getId(),
                        attemptId,
                        request,
                        authentication
                );

        entityManager.flush();

        assertEquals(
                "SUCCESS",
                firstResponse.getRefundStatus()
        );

        assertEquals(
                "SUCCESS",
                duplicateResponse.getRefundStatus()
        );

        assertEquals(
        		"This attempt's result was already processed.",
                duplicateResponse.getMessage()
        );

        assertEquals(
                "SUCCESS",
                jdbcTemplate.queryForObject(
                        """
                        SELECT refund_status
                        FROM refunds
                        WHERE id = ?
                        """,
                        String.class,
                        refund.getId()
                )
        );

        assertEquals(
                "COMPLETED",
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM cancellations
                        WHERE id = ?
                        """,
                        String.class,
                        refund.getCancellation().getId()
                )
        );
    }

    // TEST 4:
    // Refund must reference the correct cancellation and payment.

    @Test
    void shouldPersistCorrectCancellationAndPaymentReferences() {

        Refund refund = createRefund();

        entityManager.flush();

        Long storedCancellationId =
                jdbcTemplate.queryForObject(
                        """
                        SELECT cancellation_id
                        FROM refunds
                        WHERE id = ?
                        """,
                        Long.class,
                        refund.getId()
                );

        Long storedPaymentId =
                jdbcTemplate.queryForObject(
                        """
                        SELECT payment_id
                        FROM refunds
                        WHERE id = ?
                        """,
                        Long.class,
                        refund.getId()
                );

        assertEquals(
                refund.getCancellation().getId(),
                storedCancellationId
        );

        assertEquals(
                PAYMENT_ID,
                storedPaymentId
        );
    }
}