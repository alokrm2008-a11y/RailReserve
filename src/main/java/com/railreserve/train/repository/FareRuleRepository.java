package com.railreserve.train.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.railreserve.train.entity.FareRule;

public interface FareRuleRepository extends JpaRepository<FareRule, Long> {

    @Query("""
        SELECT f
        FROM FareRule f
        WHERE f.train.id = :trainId
          AND f.classType = :classType
          AND f.status = 'ACTIVE'
          AND f.effectiveFrom <= :journeyDate
          AND (
              f.effectiveTo IS NULL
              OR f.effectiveTo >= :journeyDate
          )
        ORDER BY f.effectiveFrom DESC
    """)
    List<FareRule> findApplicableRules(
            @Param("trainId") Long trainId,
            @Param("classType") String classType,
            @Param("journeyDate") LocalDate journeyDate
    );
}
