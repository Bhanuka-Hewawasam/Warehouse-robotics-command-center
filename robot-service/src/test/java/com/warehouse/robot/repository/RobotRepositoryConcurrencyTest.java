package com.warehouse.robot.repository;

import com.warehouse.robot.entity.Robot;
import com.warehouse.robot.entity.RobotStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@DataJpaTest(properties = "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RobotRepositoryConcurrencyTest {

    @Autowired
    private RobotRepository robotRepository;

    @Test
    void onlyOneConcurrentOrderCanClaimAnIdleRobot() throws Exception {
        Robot robot = robotRepository.saveAndFlush(
                new Robot("Claim-Robot", 3, 4, 80, RobotStatus.IDLE));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            List<Future<Integer>> claims = new ArrayList<>();
            claims.add(executor.submit(() -> {
                start.await();
                return robotRepository.claimForReassignment(
                        robot.getId(), 42L, RobotStatus.MOVING, RobotStatus.IDLE, 30, 3, 4);
            }));
            claims.add(executor.submit(() -> {
                start.await();
                return robotRepository.claimForReassignment(
                        robot.getId(), 43L, RobotStatus.DELIVERING, RobotStatus.IDLE, 30, 3, 4);
            }));
            start.countDown();

            assertEquals(1, claims.get(0).get() + claims.get(1).get());
            Robot claimed = robotRepository.findById(robot.getId()).orElseThrow();
            assertNotEquals(RobotStatus.IDLE, claimed.getStatus());
            if (claimed.getCurrentOrderId().equals(42L)) {
                assertEquals(RobotStatus.MOVING, claimed.getStatus());
            } else {
                assertEquals(43L, claimed.getCurrentOrderId());
                assertEquals(RobotStatus.DELIVERING, claimed.getStatus());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsClaimWhenBatteryOrExpectedCoordinatesDoNotMatch() {
        Robot robot = robotRepository.saveAndFlush(
                new Robot("Eligibility-Robot", 3, 4, 20, RobotStatus.IDLE));

        assertEquals(0, robotRepository.claimForReassignment(
                robot.getId(), 42L, RobotStatus.MOVING, RobotStatus.IDLE, 21, 3, 4));
        assertEquals(0, robotRepository.claimForReassignment(
                robot.getId(), 42L, RobotStatus.MOVING, RobotStatus.IDLE, 20, 2, 4));
        assertEquals(RobotStatus.IDLE,
                robotRepository.findById(robot.getId()).orElseThrow().getStatus());
    }

    @Test
    void conditionalClearPreservesChargingStatus() {
        Robot robot = new Robot("Charging-Robot", 3, 4, 10, RobotStatus.CHARGING);
        robot.setCurrentOrderId(42L);
        robot = robotRepository.saveAndFlush(robot);

        assertEquals(0, robotRepository.clearOrderIfAssigned(robot.getId(), 99L));
        assertEquals(1, robotRepository.clearOrderIfAssigned(robot.getId(), 42L));

        Robot cleared = robotRepository.findById(robot.getId()).orElseThrow();
        assertNull(cleared.getCurrentOrderId());
        assertEquals(RobotStatus.CHARGING, cleared.getStatus());
    }
}
