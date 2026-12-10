package com.railreserve.train.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.railreserve.train.entity.TrainRun;

public interface TrainRunRepository
        extends JpaRepository<TrainRun, Long> {

    List<TrainRun> findByTrainId(Long trainId);

    List<TrainRun> findByJourneyDate(LocalDate journeyDate);

    Optional<TrainRun> findByTrainIdAndJourneyDate(
            Long trainId,
            LocalDate journeyDate
    );

    List<TrainRun> findByTrainIdAndJourneyDateBetween(
            Long trainId,
            LocalDate startDate,
            LocalDate endDate
    );
}
