package com.railreserve.inventory.entity;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.railreserve.train.entity.TrainRun;

@Entity
@Table(name = "run_inventory_control")
public class RunInventoryControl {

    @Id
    @Column(name = "train_run_id")
    private Long trainRunId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId
    @JoinColumn(name = "train_run_id", nullable = false)
    private TrainRun trainRun;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @Column(name = "last_queue_sequence", nullable = false)
    private Long lastQueueSequence = 0L;

    @Column(
        name = "updated_at",
        nullable = false,
        insertable = false,
        updatable = false
    )
    private LocalDateTime updatedAt;

    protected RunInventoryControl() {
    }

    public Long getTrainRunId() {
        return trainRunId;
    }

    public TrainRun getTrainRun() {
        return trainRun;
    }

    public void setTrainRun(TrainRun trainRun) {
        this.trainRun = trainRun;
    }

    public Long getVersion() {
        return version;
    }

    public Long getLastQueueSequence() {
        return lastQueueSequence;
    }

    public void setLastQueueSequence(Long lastQueueSequence) {
        this.lastQueueSequence = lastQueueSequence;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}