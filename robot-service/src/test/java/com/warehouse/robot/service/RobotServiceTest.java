package com.warehouse.robot.service;

import com.warehouse.robot.dto.RobotResponse;
import com.warehouse.robot.entity.Robot;
import com.warehouse.robot.entity.RobotStatus;
import com.warehouse.robot.repository.RobotRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.lang.NonNull;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RobotServiceTest {

    @Mock
    private RobotRepository robotRepository;

    @InjectMocks
    private RobotService robotService;

    @Test
    void movesAlongXBeforeMovingAlongY() {
        Robot robot = createMovingRobot(30);
        when(robotRepository.findById(1L)).thenReturn(Optional.of(robot));
        when(robotRepository.save(robot)).thenReturn(robot);

        RobotResponse firstStep = robotService.moveOneStepToward(1L, 2, 1);
        RobotResponse secondStep = robotService.moveOneStepToward(1L, 2, 1);
        RobotResponse thirdStep = robotService.moveOneStepToward(1L, 2, 1);

        assertEquals(1, firstStep.getXPos());
        assertEquals(0, firstStep.getYPos());
        assertEquals(29, firstStep.getBatteryLevel());
        assertEquals(2, secondStep.getXPos());
        assertEquals(0, secondStep.getYPos());
        assertEquals(1, thirdStep.getYPos());
    }

    @Test
    void changesToChargingWhenBatteryFallsBelowFifteenPercent() {
        Robot robot = createMovingRobot(15);
        when(robotRepository.findById(1L)).thenReturn(Optional.of(robot));
        when(robotRepository.save(robot)).thenReturn(robot);

        RobotResponse response = robotService.moveOneStepToward(1L, 1, 0);

        assertEquals(14, response.getBatteryLevel());
        assertEquals(RobotStatus.CHARGING, response.getStatus());
    }

    @Test
    void doesNotMoveOrDrainBatteryWhenBatteryIsEmpty() {
        Robot robot = createMovingRobot(0);
        when(robotRepository.findById(1L)).thenReturn(Optional.of(robot));
        when(robotRepository.save(robot)).thenReturn(robot);

        RobotResponse response = robotService.moveOneStepToward(1L, 1, 0);

        assertEquals(0, response.getXPos());
        assertEquals(0, response.getBatteryLevel());
        assertEquals(RobotStatus.CHARGING, response.getStatus());
    }

    @Test
    void rejectsInvalidRobotIdsAndNegativeTargets() {
        assertThrows(IllegalArgumentException.class,
                () -> robotService.moveOneStepToward(0L, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> robotService.moveOneStepToward(1L, -1, 1));
    }

    private @NonNull Robot createMovingRobot(int batteryLevel) {
        Robot robot = new Robot("Robot-Test", 0, 0, batteryLevel, RobotStatus.MOVING);
        robot.setId(1L);
        robot.setCurrentOrderId(42L);
        return robot;
    }
}
