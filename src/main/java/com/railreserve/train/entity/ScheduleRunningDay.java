package com.railreserve.train.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import jakarta.persistence.ForeignKey;

@Entity
@Table(name = "schedule_running_days")
public class ScheduleRunningDay {

    @EmbeddedId
    private ScheduleRunningDayId id;

    @MapsId("scheduleId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "schedule_id",
        nullable = false,
        foreignKey = @ForeignKey(
            name = "fk_schedule_running_days_schedule"
        )
    )
    private TrainSchedule schedule;

    protected ScheduleRunningDay() {
        // Required by JPA
    }

    public ScheduleRunningDay(
            TrainSchedule schedule,
            Byte dayOfWeek) {

        this.schedule = schedule;
        this.id = new ScheduleRunningDayId(
            schedule.getId(),
            dayOfWeek
        );
    }

    public ScheduleRunningDayId getId() {
        return id;
    }

    public TrainSchedule getSchedule() {
        return schedule;
    }

    public void setSchedule(TrainSchedule schedule) {
        this.schedule = schedule;

        if (schedule != null && id != null) {
            id.setScheduleId(schedule.getId());
        }
    }

    public Byte getDayOfWeek() {
        return id != null ? id.getDayOfWeek() : null;
    }
}
