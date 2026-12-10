package com.railreserve.payment.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.railreserve.payment.entity.Payment;
import com.railreserve.payment.entity.PaymentStatus;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    List<Payment> findByBooking_Id(Long bookingId);

    Optional<Payment> findByTransactionReference(
            String transactionReference
    );

    Optional<Payment> findTopByBooking_IdOrderByCreatedAtDesc(
            Long bookingId
    );

    boolean existsByProviderIdempotencyKey(
            String providerIdempotencyKey
    );

    List<Payment> findByPaymentStatus(PaymentStatus paymentStatus);

    // Lock a payment while processing its result.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :paymentId")
    Optional<Payment> findByIdForUpdate(
            @Param("paymentId") Long paymentId
    );
}