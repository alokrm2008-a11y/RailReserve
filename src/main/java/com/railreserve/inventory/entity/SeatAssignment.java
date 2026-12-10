
package com.railreserve.inventory.entity;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.railreserve.booking.entity.BookingPassenger;
import com.railreserve.inventory.enums.SeatAssignmentStatus;
import com.railreserve.train.entity.RouteStop;
import com.railreserve.train.entity.Seat;
import com.railreserve.train.entity.TrainRun;

import jakarta.persistence.*;

@Entity
@Table(name = "seat_assignments")
public class SeatAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "train_run_id", nullable = false)
    private TrainRun trainRun;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id", nullable = false)
    private Seat seat;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_passenger_id", nullable = false)
    private BookingPassenger bookingPassenger;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_route_stop_id", nullable = false)
    private RouteStop fromRouteStop;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_route_stop_id", nullable = false)
    private RouteStop toRouteStop;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SeatAssignmentStatus status;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    // MySQL generates this column.
    // Hibernate must never insert or update it.
    @Column(
        name = "active_passenger_id",
        insertable = false,
        updatable = false
    )
    private Long activePassengerId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public SeatAssignment() {
    }

    public Long getId() {
        return id;
    }

    public TrainRun getTrainRun() {
        return trainRun;
    }

    public void setTrainRun(TrainRun trainRun) {
        this.trainRun = trainRun;
    }

    public Seat getSeat() {
        return seat;
    }

    public void setSeat(Seat seat) {
        this.seat = seat;
    }

    public BookingPassenger getBookingPassenger() {
        return bookingPassenger;
    }

    public void setBookingPassenger(BookingPassenger bookingPassenger) {
        this.bookingPassenger = bookingPassenger;
    }

    public RouteStop getFromRouteStop() {
        return fromRouteStop;
    }

    public void setFromRouteStop(RouteStop fromRouteStop) {
        this.fromRouteStop = fromRouteStop;
    }

    public RouteStop getToRouteStop() {
        return toRouteStop;
    }

    public void setToRouteStop(RouteStop toRouteStop) {
        this.toRouteStop = toRouteStop;
    }

    public SeatAssignmentStatus getStatus() {
        return status;
    }

    public void setStatus(SeatAssignmentStatus status) {
        this.status = status;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Long getActivePassengerId() {
        return activePassengerId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
