package com.railreserve.queue.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.railreserve.queue.entity.RacEntry;
import com.railreserve.queue.enums.QueueEntryStatus;

import jakarta.persistence.LockModeType;

public interface RacEntryRepository extends JpaRepository<RacEntry, Long> {

    List<RacEntry> findByTrainRun_IdOrderByPositionAsc(Long trainRunId);

    List<RacEntry> findByTrainRun_IdAndStatusOrderByPositionAsc(
            Long trainRunId,
            QueueEntryStatus status
    );

    Optional<RacEntry> findByBookingPassenger_IdAndStatus(
            Long passengerId,
            QueueEntryStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT r
        FROM RacEntry r
        WHERE r.trainRun.id = :trainRunId
          AND r.status = :status
        ORDER BY r.position ASC
    """)
    List<RacEntry> findActiveEntriesForUpdate(
            @Param("trainRunId") Long trainRunId,
            @Param("status") QueueEntryStatus status
    );

    @Query("""
        SELECT COALESCE(MAX(r.position), 0)
        FROM RacEntry r
        WHERE r.trainRun.id = :trainRunId
    """)
    Long findMaximumPosition(
            @Param("trainRunId") Long trainRunId
    );
}
