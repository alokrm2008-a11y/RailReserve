
package com.railreserve.refund.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.railreserve.refund.entity.RefundAttempt;

import jakarta.persistence.LockModeType;

public interface RefundAttemptRepository
        extends JpaRepository<RefundAttempt, Long> {

    Optional<RefundAttempt> findByIdempotencyKey(
            String idempotencyKey
    );

    Optional<RefundAttempt> findByProviderReference(
            String providerReference
    );

    Optional<RefundAttempt> findByRefund_IdAndAttemptNumber(
            Long refundId,
            Integer attemptNumber
    );

    List<RefundAttempt> findByRefund_IdOrderByAttemptNumberAsc(
            Long refundId
    );

    Optional<RefundAttempt>
    findTopByRefund_IdOrderByAttemptNumberDesc(Long refundId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT ra
        FROM RefundAttempt ra
        WHERE ra.id = :attemptId
    """)
    Optional<RefundAttempt> findByIdForUpdate(
            @Param("attemptId") Long attemptId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT ra
        FROM RefundAttempt ra
        WHERE ra.refund.id = :refundId
        ORDER BY ra.attemptNumber DESC
    """)
    List<RefundAttempt> findByRefundIdForUpdate(
            @Param("refundId") Long refundId
    );
}
