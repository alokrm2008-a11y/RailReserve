package com.railreserve.train.service;

import com.railreserve.train.entity.FareRule;
import com.railreserve.train.entity.RouteStop;
import com.railreserve.train.entity.Train;
import com.railreserve.train.repository.FareRuleRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FareCalculationServiceTest {

    @Mock
    private FareRuleRepository fareRuleRepository;

    @InjectMocks
    private FareCalculationService fareCalculationService;

    private static final Long TRAIN_ID = 1L;

    private static final LocalDate JOURNEY_DATE =
            LocalDate.of(2026, 11, 15);

    // --------------------------------------------------
    // Helper methods
    // --------------------------------------------------

    private RouteStop createStop(
            Long trainId,
            Integer sequence,
            BigDecimal distance) {

        Train train = mock(Train.class);

        lenient().when(train.getId()).thenReturn(trainId);

        RouteStop stop = mock(RouteStop.class);

        lenient().when(stop.getTrain()).thenReturn(train);
        lenient().when(stop.getStopSequence()).thenReturn(sequence);
        lenient().when(stop.getDistanceFromOriginKm()).thenReturn(distance);

        return stop;
    }

    private FareRule createValidFareRule() {

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare())
                .thenReturn(new BigDecimal("100.00"));

        when(rule.getRatePerKm())
                .thenReturn(new BigDecimal("1.0000"));

        when(rule.getClassMultiplier())
                .thenReturn(new BigDecimal("1.000"));

        when(rule.getReservationCharge())
                .thenReturn(new BigDecimal("20.00"));

        return rule;
    }

    private void mockSingleFareRule(FareRule rule) {

        when(fareRuleRepository.findApplicableRules(
                TRAIN_ID,
                "SL",
                JOURNEY_DATE
        )).thenReturn(List.of(rule));
    }

    // --------------------------------------------------
    // Test 1: Successful fare calculation
    // --------------------------------------------------

    @Test
    void shouldCalculateFareSuccessfully() {

        RouteStop source = createStop(
                TRAIN_ID,
                1,
                new BigDecimal("0.000")
        );

        RouteStop destination = createStop(
                TRAIN_ID,
                2,
                new BigDecimal("70.000")
        );

        FareRule rule = createValidFareRule();

        mockSingleFareRule(rule);

        BigDecimal actualFare =
                fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                );

        assertEquals(
                0,
                new BigDecimal("190.00").compareTo(actualFare),
                "Expected fare to be 190.00"
        );
    }

    // --------------------------------------------------
    // Test 2: Class type normalization
    // --------------------------------------------------

    @Test
    void shouldNormalizeClassTypeBeforeRepositoryLookup() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule rule = createValidFareRule();

        when(fareRuleRepository.findApplicableRules(
                TRAIN_ID,
                "SL",
                JOURNEY_DATE
        )).thenReturn(List.of(rule));

        fareCalculationService.calculateFare(
                TRAIN_ID,
                " sl ",
                JOURNEY_DATE,
                source,
                destination
        );

        verify(fareRuleRepository).findApplicableRules(
                TRAIN_ID,
                "SL",
                JOURNEY_DATE
        );
    }

    // --------------------------------------------------
    // Test 3: Null input validation
    // --------------------------------------------------

    @Test
    void shouldRejectNullInput() {

        RouteStop source = mock(RouteStop.class);
        RouteStop destination = mock(RouteStop.class);

        assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        null, "SL", JOURNEY_DATE, source, destination
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID, null, JOURNEY_DATE, source, destination
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID, "SL", null, source, destination
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID, "SL", JOURNEY_DATE, null, destination
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID, "SL", JOURNEY_DATE, source, null
                )
        );

        verifyNoInteractions(fareRuleRepository);
    }

    // --------------------------------------------------
    // Test 4: Empty class type
    // --------------------------------------------------

    @Test
    void shouldRejectEmptyClassType() {

        RouteStop source = mock(RouteStop.class);
        RouteStop destination = mock(RouteStop.class);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "   ",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "Class type cannot be empty",
                exception.getMessage()
        );

        verifyNoInteractions(fareRuleRepository);
    }

    // --------------------------------------------------
    // Test 5: Stops belonging to different trains
    // --------------------------------------------------

    @Test
    void shouldRejectStopsFromDifferentTrains() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                2L, 2, new BigDecimal("70")
        );

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "Source and destination must belong to the requested train",
                exception.getMessage()
        );

        verifyNoInteractions(fareRuleRepository);
    }

    // --------------------------------------------------
    // Test 6: Invalid route sequence
    // --------------------------------------------------

    @Test
    void shouldRejectDestinationBeforeSource() {

        RouteStop source = createStop(
                TRAIN_ID, 3, new BigDecimal("70")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("40")
        );

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "Invalid journey: destination must be after source",
                exception.getMessage()
        );

        verifyNoInteractions(fareRuleRepository);
    }

    // --------------------------------------------------
    // Test 7: Same source and destination sequence
    // --------------------------------------------------

    @Test
    void shouldRejectSameSourceAndDestinationSequence() {

        RouteStop source = createStop(
                TRAIN_ID, 2, new BigDecimal("40")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("40")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        verifyNoInteractions(fareRuleRepository);
    }

    // --------------------------------------------------
    // Test 8: Missing route distance
    // --------------------------------------------------

    @Test
    void shouldRejectMissingRouteDistance() {

        RouteStop source = createStop(
                TRAIN_ID, 1, null
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "Route distance information is missing",
                exception.getMessage()
        );

        verifyNoInteractions(fareRuleRepository);
    }

    // --------------------------------------------------
    // Test 9: Zero or negative journey distance
    // --------------------------------------------------

    @Test
    void shouldRejectNonPositiveJourneyDistance() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("70")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "Journey distance must be greater than zero",
                exception.getMessage()
        );

        verifyNoInteractions(fareRuleRepository);
    }

    // --------------------------------------------------
    // Test 10: No applicable fare rule
    // --------------------------------------------------

    @Test
    void shouldRejectWhenNoFareRuleExists() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        when(fareRuleRepository.findApplicableRules(
                TRAIN_ID,
                "SL",
                JOURNEY_DATE
        )).thenReturn(List.of());

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "No active fare rule found for this train, class and date",
                exception.getMessage()
        );
    }

    // --------------------------------------------------
    // Test 11: Multiple applicable fare rules
    // --------------------------------------------------

    @Test
    void shouldRejectMultipleApplicableFareRules() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule firstRule = mock(FareRule.class);
        FareRule secondRule = mock(FareRule.class);

        when(fareRuleRepository.findApplicableRules(
                TRAIN_ID,
                "SL",
                JOURNEY_DATE
        )).thenReturn(List.of(firstRule, secondRule));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "Multiple applicable fare rules found. "
                        + "Resolve overlapping effective dates.",
                exception.getMessage()
        );
    }

    // --------------------------------------------------
    // Test 12: Invalid fare configuration
    // --------------------------------------------------

    @Test
    void shouldRejectNullBaseFare() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare()).thenReturn(null);

        mockSingleFareRule(rule);

        assertInvalidFareConfiguration(source, destination);
    }

    @Test
    void shouldRejectNullRatePerKm() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare())
                .thenReturn(new BigDecimal("100"));

        when(rule.getRatePerKm()).thenReturn(null);

        mockSingleFareRule(rule);

        assertInvalidFareConfiguration(source, destination);
    }

    @Test
    void shouldRejectNullClassMultiplier() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare())
                .thenReturn(new BigDecimal("100"));

        when(rule.getRatePerKm())
                .thenReturn(new BigDecimal("1"));

        when(rule.getClassMultiplier()).thenReturn(null);

        mockSingleFareRule(rule);

        assertInvalidFareConfiguration(source, destination);
    }

    @Test
    void shouldRejectNullReservationCharge() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare())
                .thenReturn(new BigDecimal("100"));

        when(rule.getRatePerKm())
                .thenReturn(new BigDecimal("1"));

        when(rule.getClassMultiplier())
                .thenReturn(new BigDecimal("1"));

        when(rule.getReservationCharge()).thenReturn(null);

        mockSingleFareRule(rule);

        assertInvalidFareConfiguration(source, destination);
    }

    @Test
    void shouldRejectZeroClassMultiplier() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare())
                .thenReturn(new BigDecimal("100"));

        when(rule.getRatePerKm())
                .thenReturn(new BigDecimal("1"));

        when(rule.getClassMultiplier())
                .thenReturn(BigDecimal.ZERO);

        mockSingleFareRule(rule);

        assertInvalidFareConfiguration(source, destination);
    }

    @Test
    void shouldRejectNegativeClassMultiplier() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("70")
        );

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare())
                .thenReturn(new BigDecimal("100"));

        when(rule.getRatePerKm())
                .thenReturn(new BigDecimal("1"));

        when(rule.getClassMultiplier())
                .thenReturn(new BigDecimal("-1"));

        mockSingleFareRule(rule);

        assertInvalidFareConfiguration(source, destination);
    }

    private void assertInvalidFareConfiguration(
            RouteStop source,
            RouteStop destination) {

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                )
        );

        assertEquals(
                "Fare rule contains invalid configuration",
                exception.getMessage()
        );
    }

    // --------------------------------------------------
    // Test 13: HALF_UP rounding
    // --------------------------------------------------

    @Test
    void shouldRoundFareUsingHalfUpRounding() {

        RouteStop source = createStop(
                TRAIN_ID, 1, new BigDecimal("0")
        );

        RouteStop destination = createStop(
                TRAIN_ID, 2, new BigDecimal("1")
        );

        FareRule rule = mock(FareRule.class);

        when(rule.getBaseFare())
                .thenReturn(new BigDecimal("0.00"));

        when(rule.getRatePerKm())
                .thenReturn(new BigDecimal("1.005"));

        when(rule.getClassMultiplier())
                .thenReturn(new BigDecimal("1.000"));

        when(rule.getReservationCharge())
                .thenReturn(new BigDecimal("0.00"));

        mockSingleFareRule(rule);

        BigDecimal actualFare =
                fareCalculationService.calculateFare(
                        TRAIN_ID,
                        "SL",
                        JOURNEY_DATE,
                        source,
                        destination
                );

        assertEquals(
                0,
                new BigDecimal("1.01").compareTo(actualFare),
                "Expected HALF_UP rounding to produce 1.01"
        );
    }
}