
package com.railreserve.train.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.railreserve.train.entity.TrainSchedule;
import com.railreserve.train.entity.ScheduleStatus;

@Repository
public interface TrainScheduleRepository
        extends JpaRepository<TrainSchedule, Long> {

    List<TrainSchedule> findByTrainId(Long trainId);

    List<TrainSchedule> findByTrainIdAndStatus(
            Long trainId, ScheduleStatus status);
}
