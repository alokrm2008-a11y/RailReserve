package com.railreserve.cancellation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.railreserve.cancellation.entity.Cancellation;

public interface CancellationRepository
        extends JpaRepository<Cancellation, Long> {

    Optional<Cancellation> findByCancellationReference(
            String cancellationReference);

    List<Cancellation> findByBookingPassenger_Id(Long bookingPassengerId);
}