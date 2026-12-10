package com.railreserve.train.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.railreserve.train.entity.ScheduleRunningDay;
import com.railreserve.train.entity.ScheduleRunningDayId;

public interface ScheduleRunningDayRepository
        extends JpaRepository<ScheduleRunningDay, ScheduleRunningDayId> {

    List<ScheduleRunningDay> findBySchedule_Id(Long scheduleId);
}
