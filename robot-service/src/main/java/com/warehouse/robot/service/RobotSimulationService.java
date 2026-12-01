package com.warehouse.robot.service;

import com.warehouse.robot.entity.Robot;
import com.warehouse.robot.entity.RobotStatus;
import com.warehouse.robot.repository.RobotRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class RobotSimulationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(RobotSimulationService.class);

    private final RobotRepository robotRepository;

    public RobotSimulationService(RobotRepository robotRepository) {
        this.robotRepository = robotRepository;
    }

    @Scheduled(fixedRate = 2000)
    public void simulateRobotMovement() {
        List<Robot> movingRobots = robotRepository.findByStatus(RobotStatus.MOVING);

        for (Robot robot : movingRobots) {
            Integer previousX = robot.getXPos();
            Integer previousY = robot.getYPos();
            int newBatteryLevel = Math.max(0, robot.getBatteryLevel() - 1);

            robot.setXPos(previousX + 1);
            robot.setBatteryLevel(newBatteryLevel);

            if (newBatteryLevel < 15) {
                robot.setStatus(RobotStatus.CHARGING);
                LOGGER.info("Robot {} battery is {}%; changing status to CHARGING",
                        robot.getName(), newBatteryLevel);
            }

            Robot savedRobot = robotRepository.save(robot);
            LOGGER.info("Robot {} moved from ({}, {}) to ({}, {}); battery={}%, status={}",
                    savedRobot.getName(),
                    previousX,
                    previousY,
                    savedRobot.getXPos(),
                    savedRobot.getYPos(),
                    savedRobot.getBatteryLevel(),
                    savedRobot.getStatus());
        }
    }
}
