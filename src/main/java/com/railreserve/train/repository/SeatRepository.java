package com.railreserve.train.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.railreserve.train.entity.Seat;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByCoach_Id(Long coachId);

    List<Seat> findByCoach_IdAndStatus(
            Long coachId,
            String status
    );

    Optional<Seat> findByCoach_IdAndSeatNumber(
            Long coachId,
            String seatNumber
    );

    boolean existsByCoach_IdAndSeatNumber(
            Long coachId,
            String seatNumber
    );
}
