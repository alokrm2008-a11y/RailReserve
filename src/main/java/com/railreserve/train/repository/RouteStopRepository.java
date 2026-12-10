package com.railreserve.train.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.railreserve.train.entity.RouteStop;

public interface RouteStopRepository
        extends JpaRepository<RouteStop, Long> {

    List<RouteStop> findByTrainIdOrderByStopSequenceAsc(Long trainId);

    List<RouteStop> findByStationId(Long stationId);

    boolean existsByTrainIdAndStopSequence(
            Long trainId,
            Integer stopSequence
    );
}
