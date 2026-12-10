
package com.railreserve.train.service;

import com.railreserve.train.entity.RouteStop;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@AutoConfigureTestDatabase(
    replace = AutoConfigureTestDatabase.Replace.NONE
)
@Import(FareCalculationService.class)
class FareCalculationServiceIntegrationTest {

    @Autowired
    private FareCalculationService fareCalculationService;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldCalculateFareUsingActualMySqlData() {

        // 1. Load route stops for train ID 1
        List<RouteStop> stops = entityManager.createQuery(
            """
            SELECT rs
            FROM RouteStop rs
            WHERE rs.train.id = :trainId
            ORDER BY rs.stopSequence ASC
            """,
            RouteStop.class
        )
        .setParameter("trainId", 1L)
        .getResultList();

        // 2. Ensure at least two route stops exist
        assertTrue(
            stops.size() >= 2,
            "Train 1 must have at least two route stops"
        );

        // 3. Select the first two stops
        RouteStop source = stops.get(0);
        RouteStop destination = stops.get(1);

        // 4. Verify the seeded journey distance
        BigDecimal distance = destination
            .getDistanceFromOriginKm()
            .subtract(source.getDistanceFromOriginKm());

        assertEquals(
            0,
            distance.compareTo(new BigDecimal("70.000")),
            "Expected the first journey segment to be 70 km"
        );

        // 5. Calculate fare using the actual database fare rule
        BigDecimal actualFare = fareCalculationService.calculateFare(
            1L,
            "SL",
            LocalDate.of(2026, 11, 15),
            source,
            destination
        );

        // 6. Verify the calculated fare
        assertEquals(
            0,
            actualFare.compareTo(new BigDecimal("190.00")),
            "Expected calculated fare to be 190.00"
        );
    }
}
