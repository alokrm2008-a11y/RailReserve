package com.railreserve.cancellation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.railreserve.booking.enums.PassengerReservationStatus;
import com.railreserve.cancellation.dto.CancellationQuote;

class CancellationPolicyCalculatorTest {

    private CancellationPolicyCalculator calculator;

    private final LocalDateTime now =
            LocalDateTime.of(2026, 11, 6, 10, 0);

    @BeforeEach
    void setUp() {
        calculator = new CancellationPolicyCalculator();
    }

    @Test
    void ordinaryCancellationMoreThan48Hours() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.CONFIRMED,
                "EXPRESS",
                "SL",
                now.plusHours(60)
        );

        assertEquals(new BigDecimal("120.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("880.00"),
                quote.refundAmount());
    }

    @Test
    void ordinaryCancellationBetween48And12Hours() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.CONFIRMED,
                "EXPRESS",
                "SL",
                now.plusHours(24)
        );

        assertEquals(new BigDecimal("250.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("750.00"),
                quote.refundAmount());
    }

    @Test
    void ordinaryCancellationBetween12And4Hours() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.CONFIRMED,
                "EXPRESS",
                "SL",
                now.plusHours(8)
        );

        assertEquals(new BigDecimal("500.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("500.00"),
                quote.refundAmount());
    }

    @Test
    void ordinaryCancellationUnder4HoursGetsNoRefund() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.CONFIRMED,
                "EXPRESS",
                "SL",
                now.plusHours(3)
        );

        assertEquals(new BigDecimal("1000.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("0.00"),
                quote.refundAmount());
    }

    @Test
    void classMinimumAppliesWhenPercentageIsLower() {

        CancellationQuote quote = calculate(
                "400.00",
                PassengerReservationStatus.CONFIRMED,
                "EXPRESS",
                "SL",
                now.plusHours(24)
        );

        assertEquals(new BigDecimal("120.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("280.00"),
                quote.refundAmount());
    }

    @Test
    void specialTrainMoreThan72Hours() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.CONFIRMED,
                "VANDE BHARAT SLEEPER",
                "SL",
                now.plusHours(80)
        );

        assertEquals(new BigDecimal("250.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("750.00"),
                quote.refundAmount());
    }

    @Test
    void specialTrainBetween72And8Hours() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.CONFIRMED,
                "AMRIT BHARAT II",
                "SL",
                now.plusHours(24)
        );

        assertEquals(new BigDecimal("500.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("500.00"),
                quote.refundAmount());
    }

    @Test
    void specialTrainUnder8HoursGetsNoRefund() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.CONFIRMED,
                "VANDE BHARAT SLEEPER",
                "SL",
                now.plusHours(5)
        );

        assertEquals(
                new BigDecimal("1000.00"),
                quote.cancellationCharge()
        );

        assertEquals(
                new BigDecimal("0.00"),
                quote.refundAmount()
        );

        assertEquals(false, quote.requiresTdr());
    }

    @Test
    void racPassengerPaysClerkage() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.RAC,
                "EXPRESS",
                null,
                now.plusHours(10)
        );

        assertEquals(new BigDecimal("60.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("940.00"),
                quote.refundAmount());
    }

    @Test
    void waitingPassengerPaysClerkage() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.WAITING,
                "EXPRESS",
                null,
                now.plusHours(10)
        );

        assertEquals(new BigDecimal("60.00"),
                quote.cancellationCharge());

        assertEquals(new BigDecimal("940.00"),
                quote.refundAmount());
    }

    @Test
    void racAfterCutoffIsNotTreatedAsNormalRefund() {

        CancellationQuote quote = calculate(
                "1000.00",
                PassengerReservationStatus.RAC,
                "EXPRESS",
                null,
                now.plusMinutes(15)
        );

        assertEquals(new BigDecimal("0.00"),
                quote.refundAmount());

        assertEquals(
                "RAC_WL_CUTOFF_PASSED",
                quote.policyCode()
        );
    }

    @Test
    void unsupportedOrdinaryClassIsRejected() {

        assertThrows(
                IllegalArgumentException.class,
                () -> calculate(
                        "1000.00",
                        PassengerReservationStatus.CONFIRMED,
                        "EXPRESS",
                        "UNKNOWN",
                        now.plusHours(60)
                )
        );
    }

    private CancellationQuote calculate(
            String fare,
            PassengerReservationStatus status,
            String trainType,
            String classType,
            LocalDateTime departure) {

        return calculator.calculate(
                new BigDecimal(fare),
                status,
                trainType,
                classType,
                departure,
                now
        );
    }
}