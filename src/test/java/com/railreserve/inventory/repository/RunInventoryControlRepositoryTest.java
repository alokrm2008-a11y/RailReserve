package com.railreserve.inventory.repository;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.railreserve.inventory.entity.RunInventoryControl;

@SpringBootTest
class RunInventoryControlRepositoryTest {

    @Autowired
    private RunInventoryControlRepository repository;

    @Test
    void shouldFindInventoryControlByTrainRunId() {

        RunInventoryControl control = repository
                .findByTrainRunId(1L)
                .orElseThrow(() ->
                    new AssertionError("Inventory record not found"));

        System.out.println("===== INVENTORY CONTROL TEST =====");

        System.out.println("Train Run ID: " + control.getTrainRunId());
        System.out.println("Version: " + control.getVersion());
        System.out.println("Queue Sequence: " + control.getLastQueueSequence());
        System.out.println("Updated At: " + control.getUpdatedAt());

        assertEquals(1L, control.getTrainRunId());
        assertEquals(0L, control.getVersion());
        assertEquals(0L, control.getLastQueueSequence());
    }

    @Test
    @Transactional
    void shouldLockInventoryControlForUpdate() {

        RunInventoryControl control = repository
                .findByTrainRunIdForUpdate(1L)
                .orElseThrow(() ->
                    new AssertionError("Inventory record not found"));

        System.out.println("===== PESSIMISTIC LOCK TEST =====");

        System.out.println("Train Run ID: " + control.getTrainRunId());
        System.out.println("Version: " + control.getVersion());

        assertNotNull(control);
        assertEquals(1L, control.getTrainRunId());
    }
}
