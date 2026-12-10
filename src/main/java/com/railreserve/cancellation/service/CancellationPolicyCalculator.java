package com.railreserve.cancellation.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.railreserve.booking.enums.PassengerReservationStatus;
import com.railreserve.cancellation.dto.CancellationQuote;

@Component
public class CancellationPolicyCalculator {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private static final BigDecimal CLERKAGE =
            new BigDecimal("60.00");

    private static final BigDecimal TWENTY_FIVE_PERCENT =
            new BigDecimal("0.25");

    private static final BigDecimal FIFTY_PERCENT =
            new BigDecimal("0.50");

    /*
     * Minimum cancellation charges for ordinary confirmed tickets.
     *
     * GST, where applicable, is not included in these base values.
     */
    private static final Map<String, BigDecimal> CLASS_MINIMUMS =
            Map.ofEntries(
                    Map.entry("1A", new BigDecimal("240.00")),
                    Map.entry("EC", new BigDecimal("240.00")),
                    Map.entry("EA", new BigDecimal("240.00")),

                    Map.entry("FC", new BigDecimal("200.00")),
                    Map.entry("2A", new BigDecimal("200.00")),

                    Map.entry("CC", new BigDecimal("180.00")),
                    Map.entry("3A", new BigDecimal("180.00")),
                    Map.entry("3E", new BigDecimal("180.00")),

                    Map.entry("SL", new BigDecimal("120.00")),

                    Map.entry("2S", new BigDecimal("60.00"))
            );

    public CancellationQuote calculate(
            BigDecimal fare,
            PassengerReservationStatus reservationStatus,
            String trainType,
            String classType,
            LocalDateTime departureDateTime,
            LocalDateTime cancellationDateTime) {

        validateInputs(
                fare,
                reservationStatus,
                departureDateTime,
                cancellationDateTime
        );

        BigDecimal normalizedFare = money(fare);

        if (normalizedFare.compareTo(ZERO) == 0) {
            return quote(
                    normalizedFare,
                    ZERO,
                    "ZERO_FARE",
                    "The passenger fare is zero."
            );
        }

        /*
         * RAC and Waiting List tickets use clerkage treatment.
         *
         * This implementation is limited to cancellation before
         * the 30-minute cutoff. Post-cutoff cases require separate
         * chart/TDR handling.
         */
        if (reservationStatus == PassengerReservationStatus.RAC
                || reservationStatus == PassengerReservationStatus.WAITING) {

            Duration remaining = Duration.between(
                    cancellationDateTime,
                    departureDateTime
            );

            if (remaining.isNegative()
                    || remaining.compareTo(Duration.ofMinutes(30)) < 0) {

                return tdrRequiredQuote(
                        normalizedFare,
                        "RAC_WL_CUTOFF_PASSED",
                        "The RAC/Waiting List cancellation cutoff has passed. "
                                + "This case requires separate TDR handling."
                );
            }

            BigDecimal charge = normalizedFare.min(CLERKAGE);

            return quote(
                    normalizedFare,
                    charge,
                    "RAC_WL_CLERKAGE",
                    "RAC/Waiting List cancellation: clerkage of up to ₹60."
            );
        }

        if (reservationStatus != PassengerReservationStatus.CONFIRMED) {
            throw new IllegalArgumentException(
                    "Cancellation policy supports CONFIRMED, RAC and WAITING "
                            + "passengers only."
            );
        }

        Duration remaining = Duration.between(
                cancellationDateTime,
                departureDateTime
        );

        if (remaining.isNegative() || remaining.isZero()) {
            return noRefund(
                    normalizedFare,
                    "DEPARTURE_PASSED",
                    "Departure time has passed."
            );
        }

        if (isSpecialTrain(trainType)) {
            return calculateSpecialTrainRefund(
                    normalizedFare,
                    remaining
            );
        }

        return calculateOrdinaryTrainRefund(
                normalizedFare,
                classType,
                remaining
        );
    }

    private CancellationQuote calculateSpecialTrainRefund(
            BigDecimal fare,
            Duration remaining) {

        Duration seventyTwoHours = Duration.ofHours(72);
        Duration eightHours = Duration.ofHours(8);

        if (remaining.compareTo(seventyTwoHours) > 0) {

            BigDecimal charge = percentage(
                    fare,
                    TWENTY_FIVE_PERCENT
            );

            return quote(
                    fare,
                    charge,
                    "SPECIAL_72_8_OVER_72",
                    "Special-train cancellation more than 72 hours "
                            + "before departure: 25% charge."
            );
        }

        if (remaining.compareTo(eightHours) >= 0) {

            BigDecimal charge = percentage(
                    fare,
                    FIFTY_PERCENT
            );

            return quote(
                    fare,
                    charge,
                    "SPECIAL_72_8_BETWEEN",
                    "Special-train cancellation from 72 to 8 hours "
                            + "before departure: 50% charge."
            );
        }

        return noRefund(
                fare,
                "SPECIAL_72_8_UNDER_8",
                "Special-train cancellation under 8 hours "
                        + "before departure: no refund."
        );
    }

    private CancellationQuote calculateOrdinaryTrainRefund(
            BigDecimal fare,
            String classType,
            Duration remaining) {

        Duration fortyEightHours = Duration.ofHours(48);
        Duration twelveHours = Duration.ofHours(12);
        Duration fourHours = Duration.ofHours(4);

        BigDecimal minimum = getClassMinimum(classType);

        if (remaining.compareTo(fortyEightHours) > 0) {

            return quote(
                    fare,
                    minimum,
                    "ORDINARY_OVER_48",
                    "Cancellation more than 48 hours before departure: "
                            + "class minimum charge."
            );
        }

        if (remaining.compareTo(twelveHours) >= 0) {

            BigDecimal percentageCharge = percentage(
                    fare,
                    TWENTY_FIVE_PERCENT
            );

            BigDecimal charge = minimum.max(percentageCharge);

            return quote(
                    fare,
                    charge,
                    "ORDINARY_48_12",
                    "Cancellation from 48 to 12 hours before departure: "
                            + "25% of fare or class minimum, whichever is higher."
            );
        }

        if (remaining.compareTo(fourHours) >= 0) {

            BigDecimal percentageCharge = percentage(
                    fare,
                    FIFTY_PERCENT
            );

            BigDecimal charge = minimum.max(percentageCharge);

            return quote(
                    fare,
                    charge,
                    "ORDINARY_12_4",
                    "Cancellation from 12 to 4 hours before departure: "
                            + "50% of fare or class minimum, whichever is higher."
            );
        }

        return noRefund(
                fare,
                "ORDINARY_UNDER_4",
                "Cancellation under 4 hours before departure: no refund."
        );
    }

    private BigDecimal getClassMinimum(String classType) {

        if (classType == null || classType.isBlank()) {
            throw new IllegalArgumentException(
                    "Class type is required for ordinary confirmed tickets."
            );
        }

        String normalized = classType
                .trim()
                .toUpperCase(Locale.ROOT)
                .replace(" ", "")
                .replace("-", "");

        BigDecimal minimum = CLASS_MINIMUMS.get(normalized);

        if (minimum == null) {
            throw new IllegalArgumentException(
                    "Unsupported class type: " + classType
            );
        }

        return minimum;
    }

    private boolean isSpecialTrain(String trainType) {

        if (trainType == null) {
            return false;
        }

        String normalized = trainType
                .trim()
                .toUpperCase(Locale.ROOT)
                .replace("_", " ")
                .replace("-", " ")
                .replaceAll("\\s+", " ");

        return normalized.contains("VANDE BHARAT SLEEPER")
                || normalized.contains("AMRIT BHARAT II");
    }

    private BigDecimal percentage(
            BigDecimal fare,
            BigDecimal rate) {

        return money(fare.multiply(rate));
    }

    private BigDecimal money(BigDecimal amount) {

        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private CancellationQuote noRefund(
            BigDecimal fare,
            String policyCode,
            String explanation) {

        return quote(
                fare,
                fare,
                policyCode,
                explanation
        );
    }

    private CancellationQuote quote(
            BigDecimal fare,
            BigDecimal charge,
            String policyCode,
            String explanation) {

        BigDecimal normalizedCharge = money(charge);

        BigDecimal refund = money(
                fare.subtract(normalizedCharge).max(ZERO)
        );

        return new CancellationQuote(
                money(fare),
                normalizedCharge,
                refund,
                policyCode,
                explanation,
                false
        );
    }

    private CancellationQuote tdrRequiredQuote(
            BigDecimal fare,
            String policyCode,
            String explanation) {

        return new CancellationQuote(
                money(fare),
                ZERO,
                ZERO,
                policyCode,
                explanation,
                true
        );
    }

    private void validateInputs(
            BigDecimal fare,
            PassengerReservationStatus reservationStatus,
            LocalDateTime departureDateTime,
            LocalDateTime cancellationDateTime) {

        if (fare == null || fare.compareTo(ZERO) < 0) {
            throw new IllegalArgumentException(
                    "Fare cannot be null or negative."
            );
        }

        if (reservationStatus == null) {
            throw new IllegalArgumentException(
                    "Reservation status is required."
            );
        }

        if (departureDateTime == null || cancellationDateTime == null) {
            throw new IllegalArgumentException(
                    "Departure and cancellation date-times are required."
            );
        }
    }
}