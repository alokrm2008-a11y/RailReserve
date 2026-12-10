package com.railreserve.inventory.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.railreserve.inventory.entity.SeatAssignment;
import com.railreserve.inventory.enums.SeatAssignmentStatus;

import jakarta.persistence.LockModeType;

public interface SeatAssignmentRepository
        extends JpaRepository<SeatAssignment, Long> {

    List<SeatAssignment> findByTrainRun_Id(Long trainRunId);

    List<SeatAssignment> findBySeat_Id(Long seatId);

    List<SeatAssignment> findByBookingPassenger_Id(Long passengerId);

    List<SeatAssignment> findByTrainRun_IdAndStatus(
            Long trainRunId,
            SeatAssignmentStatus status
    );

    // Check whether a seat is already occupied for the requested segment
    @Query("""
        SELECT COUNT(sa)
        FROM SeatAssignment sa
        WHERE sa.trainRun.id = :trainRunId
          AND sa.seat.id = :seatId
          AND (
              sa.status = :confirmedStatus
              OR (
                  sa.status = :heldStatus
                  AND sa.expiresAt > :now
              )
          )
          AND sa.fromRouteStop.stopSequence < :destinationSequence
          AND :sourceSequence < sa.toRouteStop.stopSequence
    """)
    long countOverlappingAssignments(
            @Param("trainRunId") Long trainRunId,
            @Param("seatId") Long seatId,
            @Param("sourceSequence") Integer sourceSequence,
            @Param("destinationSequence") Integer destinationSequence,
            @Param("now") LocalDateTime now,
            @Param("confirmedStatus") SeatAssignmentStatus confirmedStatus,
            @Param("heldStatus") SeatAssignmentStatus heldStatus
    );
    
    @Query("""
    	    SELECT COUNT(sa)
    	    FROM SeatAssignment sa
    	    WHERE sa.bookingPassenger.booking.id = :bookingId
    	      AND sa.status = :heldStatus
    	      AND sa.expiresAt > :now
    	    """)
    	long countActiveHoldsForBooking(
    	        @Param("bookingId") Long bookingId,
    	        @Param("heldStatus") SeatAssignmentStatus heldStatus,
    	        @Param("now") LocalDateTime now
    	);
    
    @Query("""
    	    SELECT COUNT(DISTINCT sa.bookingPassenger.id)
    	    FROM SeatAssignment sa
    	    WHERE sa.bookingPassenger.booking.id = :bookingId
    	      AND sa.status = :heldStatus
    	      AND sa.expiresAt > :now
    	    """)
    	long countPassengersWithActiveHolds(
    	        @Param("bookingId") Long bookingId,
    	        @Param("heldStatus") SeatAssignmentStatus heldStatus,
    	        @Param("now") LocalDateTime now
    	);
    
    // Lock active seat holds while confirming a booking.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT sa
        FROM SeatAssignment sa
        WHERE sa.bookingPassenger.booking.id = :bookingId
          AND sa.status = :heldStatus
          AND sa.expiresAt > :now
    """)
    List<SeatAssignment> findActiveHoldsForBookingForUpdate(
            @Param("bookingId") Long bookingId,
            @Param("heldStatus") SeatAssignmentStatus heldStatus,
            @Param("now") LocalDateTime now
    );
    
 	// Lock every assignment belonging to a passenger.
 	// The service will filter active assignments after acquiring the locks.
 	@Lock(LockModeType.PESSIMISTIC_WRITE)
 	@Query("""
 	    SELECT sa
 	    FROM SeatAssignment sa
 	    WHERE sa.bookingPassenger.id = :passengerId
 	    ORDER BY sa.id ASC
 	""")
 	List<SeatAssignment> findByPassengerIdForUpdate(
 	        @Param("passengerId") Long passengerId
 	);
   
}