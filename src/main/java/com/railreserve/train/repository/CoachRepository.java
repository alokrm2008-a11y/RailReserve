
package com.railreserve.train.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.railreserve.train.entity.Coach;

public interface CoachRepository extends JpaRepository<Coach, Long> {

    List<Coach> findByTrainId(Long trainId);

    List<Coach> findByTrainIdAndStatus(Long trainId, String status);

    Optional<Coach> findByTrainIdAndCoachNumber(
            Long trainId,
            String coachNumber
    );

    boolean existsByTrainIdAndCoachNumber(
            Long trainId,
            String coachNumber
    );
}
