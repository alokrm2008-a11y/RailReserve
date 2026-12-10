package com.railreserve.refund.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.railreserve.refund.entity.Refund;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    Optional<Refund> findByCancellation_Id(Long cancellationId);

    List<Refund> findByPayment_Id(Long paymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT r FROM Refund r
        WHERE r.id = :refundId
    """)
    Optional<Refund> findByIdForUpdate(
            @Param("refundId") Long refundId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT r FROM Refund r
        WHERE r.cancellation.id = :cancellationId
    """)
    Optional<Refund> findByCancellationIdForUpdate(
            @Param("cancellationId") Long cancellationId);
}