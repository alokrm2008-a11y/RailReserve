
package com.railreserve.train.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

import com.railreserve.train.entity.FareRule;

@DataJpaTest
@AutoConfigureTestDatabase(
    replace = AutoConfigureTestDatabase.Replace.NONE
)
class FareRuleRepositoryIntegrationTest {

    @Autowired
    private FareRuleRepository fareRuleRepository;

    @Test
    void shouldFindApplicableActiveFareRuleFromMySql() {

        Long trainId = 1L;
        String classType = "SL";
        LocalDate journeyDate = LocalDate.of(2026, 11, 15);

        List<FareRule> rules =
                fareRuleRepository.findApplicableRules(
                        trainId,
                        classType,
                        journeyDate
                );

        assertFalse(rules.isEmpty());

        FareRule rule = rules.get(0);

        assertEquals(trainId, rule.getTrain().getId());
        assertEquals(classType, rule.getClassType());
        assertEquals("ACTIVE", rule.getStatus());

        assertEquals(
                LocalDate.of(2026, 1, 1),
                rule.getEffectiveFrom()
        );

        assertNull(rule.getEffectiveTo());
    }
}
