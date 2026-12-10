package com.railreserve.train.entity;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class ScheduleRunningDayId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "day_of_week", nullable = false)
    private Byte dayOfWeek;

    protected ScheduleRunningDayId() {
        // Required by JPA
    }

    public ScheduleRunningDayId(Long scheduleId, Byte dayOfWeek) {
        this.scheduleId = scheduleId;
        this.dayOfWeek = dayOfWeek;
    }

    public Long getScheduleId() {
        return scheduleId;
    }

    public void setScheduleId(Long scheduleId) {
        this.scheduleId = scheduleId;
    }

    public Byte getDayOfWeek() {
        return dayOfWeek;
    }

    public void setDayOfWeek(Byte dayOfWeek) {
        this.dayOfWeek = dayOfWeek;
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }

        if (!(object instanceof ScheduleRunningDayId)) {
            return false;
        }

        ScheduleRunningDayId that = (ScheduleRunningDayId) object;

        return Objects.equals(scheduleId, that.scheduleId)
                && Objects.equals(dayOfWeek, that.dayOfWeek);
    }

    @Override
    public int hashCode() {
        return Objects.hash(scheduleId, dayOfWeek);
    }
}
