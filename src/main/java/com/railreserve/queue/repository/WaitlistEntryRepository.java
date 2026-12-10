package com.railreserve.queue.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.railreserve.queue.entity.WaitlistEntry;
import com.railreserve.queue.enums.QueueEntryStatus;

import jakarta.persistence.LockModeType;

public interface WaitlistEntryRepository
        extends JpaRepository<WaitlistEntry, Long> {

    List<WaitlistEntry> findByTrainRun_IdOrderByPositionAsc(Long trainRunId);

    List<WaitlistEntry> findByTrainRun_IdAndStatusOrderByPositionAsc(
            Long trainRunId,
            QueueEntryStatus status
    );

    Optional<WaitlistEntry> findByBookingPassenger_IdAndStatus(
            Long passengerId,
            QueueEntryStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT w
        FROM WaitlistEntry w
        WHERE w.trainRun.id = :trainRunId
          AND w.status = :status
        ORDER BY w.position ASC
    """)
    List<WaitlistEntry> findActiveEntriesForUpdate(
            @Param("trainRunId") Long trainRunId,
            @Param("status") QueueEntryStatus status
    );

    @Query("""
        SELECT COALESCE(MAX(w.position), 0)
        FROM WaitlistEntry w
        WHERE w.trainRun.id = :trainRunId
    """)
    Long findMaximumPosition(
            @Param("trainRunId") Long trainRunId
    );
}
