
package com.railreserve.inventory.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.inventory.enums.SeatAssignmentStatus;

@SpringBootTest
@Transactional
class SeatAssignmentRepositoryTest {

    @Autowired
    private SeatAssignmentRepository seatAssignmentRepository;

    private long count(Long seatId, Integer from, Integer to) {

        return seatAssignmentRepository.countOverlappingAssignments(
                1L,
                seatId,
                from,
                to,
                LocalDateTime.now(),
                SeatAssignmentStatus.CONFIRMED,
                SeatAssignmentStatus.HELD
        );
    }

    @Test
    void shouldDetectOverlappingAndAdjacentSegments() {

        // Existing confirmed assignment: 1 -> 2
        assertEquals(1L, count(1L, 1, 2));

        // Adjacent segment: 2 -> 3
        assertEquals(0L, count(1L, 2, 3));

        // Overlapping segment: 1 -> 3
        assertEquals(1L, count(1L, 1, 3));

        // Non-overlapping segment: 3 -> 4
        assertEquals(0L, count(1L, 3, 4));

        // Starts where the confirmed assignment ends
        assertEquals(0L, count(1L, 2, 4));
    }
}
