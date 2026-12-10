package com.railreserve.train.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.train.entity.FareRule;
import com.railreserve.train.entity.RouteStop;
import com.railreserve.train.repository.FareRuleRepository;

@Service
@Transactional(readOnly = true)
public class FareCalculationService {

    private final FareRuleRepository fareRuleRepository;

    public FareCalculationService(FareRuleRepository fareRuleRepository) {
        this.fareRuleRepository = fareRuleRepository;
    }

    public BigDecimal calculateFare(
            Long trainId,
            String classType,
            LocalDate journeyDate,
            RouteStop source,
            RouteStop destination) {

        // 1. Validate input
        if (trainId == null || classType == null || journeyDate == null
                || source == null || destination == null) {
            throw new IllegalArgumentException(
                    "Fare calculation details cannot be null");
        }

        classType = classType.trim().toUpperCase(Locale.ROOT);

        if (classType.isEmpty()) {
            throw new IllegalArgumentException(
                    "Class type cannot be empty");
        }

        // 2. Validate that both stops belong to the requested train
        if (source.getTrain() == null
                || destination.getTrain() == null
                || !trainId.equals(source.getTrain().getId())
                || !trainId.equals(destination.getTrain().getId())) {

            throw new IllegalArgumentException(
                    "Source and destination must belong to the requested train");
        }

        // 3. Validate route sequence
        if (source.getStopSequence() == null
                || destination.getStopSequence() == null
                || source.getStopSequence() >= destination.getStopSequence()) {

            throw new IllegalArgumentException(
                    "Invalid journey: destination must be after source");
        }

        // 4. Calculate journey distance
        BigDecimal sourceDistance = source.getDistanceFromOriginKm();
        BigDecimal destinationDistance =
                destination.getDistanceFromOriginKm();

        if (sourceDistance == null || destinationDistance == null) {
            throw new IllegalStateException(
                    "Route distance information is missing");
        }

        BigDecimal distance = destinationDistance.subtract(sourceDistance);

        if (distance.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Journey distance must be greater than zero");
        }

        // 5. Find applicable fare rules
        List<FareRule> rules =
                fareRuleRepository.findApplicableRules(
                        trainId,
                        classType,
                        journeyDate
                );

        if (rules.isEmpty()) {
            throw new IllegalStateException(
                    "No active fare rule found for this train, class and date");
        }

        if (rules.size() > 1) {
            throw new IllegalStateException(
                    "Multiple applicable fare rules found. "
                    + "Resolve overlapping effective dates.");
        }

        FareRule rule = rules.get(0);

        // 6. Validate fare configuration
        if (rule.getBaseFare() == null
                || rule.getRatePerKm() == null
                || rule.getClassMultiplier() == null
                || rule.getReservationCharge() == null
                || rule.getClassMultiplier()
                        .compareTo(BigDecimal.ZERO) <= 0) {

            throw new IllegalStateException(
                    "Fare rule contains invalid configuration");
        }

        // 7. Calculate fare
        BigDecimal distanceFare =
                distance.multiply(rule.getRatePerKm());

        BigDecimal subtotal =
                rule.getBaseFare().add(distanceFare);

        BigDecimal classFare =
                subtotal.multiply(rule.getClassMultiplier());

        BigDecimal totalFare =
                classFare.add(rule.getReservationCharge());

        // 8. Round to two decimal places
        return totalFare.setScale(2, RoundingMode.HALF_UP);
    }
}


/*
	The formula is:
	
	F=(B+(D*R))* M+C
	
	Where:
	- B = Base fare
	- D = Journey distance in km
	- R = Rate per km
	- M = Class multiplier
	- C = Reservation charge
*/
