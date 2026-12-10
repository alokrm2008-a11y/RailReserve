
package com.railreserve.inventory.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.railreserve.inventory.entity.RunInventoryControl;

public interface RunInventoryControlRepository
        extends JpaRepository<RunInventoryControl, Long> {

    Optional<RunInventoryControl> findByTrainRunId(Long trainRunId);

    boolean existsByTrainRunId(Long trainRunId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT r
        FROM RunInventoryControl r
        WHERE r.trainRunId = :trainRunId
    """)
    Optional<RunInventoryControl> findByTrainRunIdForUpdate(
            @Param("trainRunId") Long trainRunId
    );
}
