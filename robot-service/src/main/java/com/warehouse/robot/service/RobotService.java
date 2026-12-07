package com.warehouse.robot.service;

import com.warehouse.robot.dto.RobotRequest;
import com.warehouse.robot.dto.RobotReassignmentClaimRequest;
import com.warehouse.robot.dto.RobotResponse;
import com.warehouse.robot.entity.Robot;
import com.warehouse.robot.entity.RobotStatus;
import com.warehouse.robot.messaging.BatteryLowEventPublisher;
import com.warehouse.robot.repository.RobotRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

/**
 * All business logic for robots lives here. The Controller only handles
 * HTTP concerns (status codes, request/response mapping) and delegates
 * the actual work to this class.
 */
@Service
public class RobotService {

    private static final Logger LOGGER = LoggerFactory.getLogger(RobotService.class);

    private final RobotRepository robotRepository;
    private final BatteryLowEventPublisher batteryLowEventPublisher;

    @Autowired
    public RobotService(
            RobotRepository robotRepository,
            BatteryLowEventPublisher batteryLowEventPublisher) {
        this.robotRepository = robotRepository;
        this.batteryLowEventPublisher = batteryLowEventPublisher;
    }

    // Create a new robot, starting as IDLE
    public RobotResponse createRobot(RobotRequest request) {
        if (robotRepository.existsByName(request.getName())) {
            throw new IllegalArgumentException("A robot named '" + request.getName() + "' already exists");
        }

        Robot robot = new Robot(
                request.getName(),
                request.getXPos(),
                request.getYPos(),
                request.getBatteryLevel(),
                RobotStatus.IDLE
        );

        Robot saved = robotRepository.save(robot);
        return RobotResponse.fromEntity(saved);
    }

    // Get every robot in the system
    public List<RobotResponse> getAllRobots() {
        return robotRepository.findAll()
                .stream()
                .map(RobotResponse::fromEntity)
                .collect(Collectors.toList());
    }

    // Get a single robot by ID, or throw if it doesn't exist
    public RobotResponse getRobotById(Long id) {
        Robot robot = findRobotOrThrow(id);
        return RobotResponse.fromEntity(robot);
    }

    // Get every robot currently in a given status (e.g. all IDLE robots)
    public List<RobotResponse> getRobotsByStatus(RobotStatus status) {
        return robotRepository.findByStatus(status)
                .stream()
                .map(RobotResponse::fromEntity)
                .collect(Collectors.toList());
    }

    // Update a robot's live position and battery level (called by the simulation engine)
    public RobotResponse updatePositionAndBattery(Long id, Integer xPos, Integer yPos, Integer batteryLevel) {
        Robot robot = findRobotOrThrow(id);
        robot.setXPos(xPos);
        robot.setYPos(yPos);
        robot.setBatteryLevel(batteryLevel);
        Robot saved = robotRepository.save(robot);
        return RobotResponse.fromEntity(saved);
    }

    // Move one grid cell toward the target, prioritizing X before Y
    public RobotResponse moveOneStepToward(Long id, Integer targetX, Integer targetY) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("Robot ID must be greater than zero");
        }
        if (targetX == null || targetY == null) {
            throw new IllegalArgumentException("Target coordinates are required");
        }
        if (targetX < 0 || targetY < 0) {
            throw new IllegalArgumentException("Target coordinates must be zero or greater");
        }

        Robot robot = findRobotOrThrow(id);
        if (robot.getCurrentOrderId() == null) {
            throw new IllegalArgumentException("Robot must have an assigned order to move");
        }
        if (robot.getStatus() != RobotStatus.MOVING && robot.getStatus() != RobotStatus.DELIVERING) {
            throw new IllegalArgumentException("Robot must be MOVING or DELIVERING to move");
        }

        if (robot.getBatteryLevel() <= 0) {
            robot.setStatus(RobotStatus.CHARGING);
            LOGGER.info("Robot {} has no battery remaining; changing status to CHARGING", robot.getName());
            return RobotResponse.fromEntity(robotRepository.save(robot));
        }

        Integer previousX = robot.getXPos();
        Integer previousY = robot.getYPos();

        if (!previousX.equals(targetX)) {
            robot.setXPos(previousX + Integer.compare(targetX, previousX));
        } else if (!previousY.equals(targetY)) {
            robot.setYPos(previousY + Integer.compare(targetY, previousY));
        } else {
            LOGGER.info("Robot {} is already at target ({}, {})", robot.getName(), targetX, targetY);
            return RobotResponse.fromEntity(robot);
        }

        int previousBatteryLevel = robot.getBatteryLevel();
        int newBatteryLevel = Math.max(0, previousBatteryLevel - 1);
        robot.setBatteryLevel(newBatteryLevel);
        boolean crossedLowBatteryThreshold = previousBatteryLevel >= 15 && newBatteryLevel < 15;
        if (newBatteryLevel < 15) {
            robot.setStatus(RobotStatus.CHARGING);
            LOGGER.info("Robot {} battery is {}%; changing status to CHARGING",
                    robot.getName(), newBatteryLevel);
        }

        Robot savedRobot = robotRepository.save(robot);
        if (crossedLowBatteryThreshold) {
            batteryLowEventPublisher.publishBatteryLow(
                    savedRobot.getId(),
                    savedRobot.getCurrentOrderId(),
                    savedRobot.getBatteryLevel());
        }

        LOGGER.info("Robot {} moved one step from ({}, {}) to ({}, {}); battery={}%, status={}",
                savedRobot.getName(),
                previousX,
                previousY,
                savedRobot.getXPos(),
                savedRobot.getYPos(),
                savedRobot.getBatteryLevel(),
                savedRobot.getStatus());
        return RobotResponse.fromEntity(savedRobot);
    }

    // Change a robot's status (e.g. IDLE -> MOVING, or MOVING -> CHARGING)
    public RobotResponse updateStatus(Long id, RobotStatus newStatus) {
        Robot robot = findRobotOrThrow(id);
        robot.setStatus(newStatus);
        Robot saved = robotRepository.save(robot);
        return RobotResponse.fromEntity(saved);
    }

    // Assign an order to a robot
    @Transactional
    public RobotResponse assignOrder(Long id, Long orderId) {
        findRobotOrThrow(id);
        if (robotRepository.assignIfIdle(id, orderId, RobotStatus.IDLE, RobotStatus.MOVING) != 1) {
            throw new RobotClaimConflictException(
                    "Robot " + id + " is not available for order " + orderId);
        }
        return getRobotById(id);
    }

    // Clear a robot's assigned order (e.g. after delivery completes, or before reassignment)
    public RobotResponse clearOrder(Long id) {
        Robot robot = findRobotOrThrow(id);
        robot.setCurrentOrderId(null);
        Robot saved = robotRepository.save(robot);
        return RobotResponse.fromEntity(saved);
    }

    @Transactional
    public RobotResponse claimForReassignment(Long id, RobotReassignmentClaimRequest request) {
        if (request.getTargetStatus() != RobotStatus.MOVING
                && request.getTargetStatus() != RobotStatus.DELIVERING) {
            throw new IllegalArgumentException("Reassigned robot must be MOVING or DELIVERING");
        }

        Robot robot = findRobotOrThrow(id);
        if (request.getOrderId().equals(robot.getCurrentOrderId())) {
            if (request.getTargetStatus() == robot.getStatus()) {
                return RobotResponse.fromEntity(robot);
            }
            if ((robot.getStatus() == RobotStatus.MOVING || robot.getStatus() == RobotStatus.DELIVERING)
                    && robotRepository.updateReassignmentStatus(
                    id, request.getOrderId(), robot.getStatus(), request.getTargetStatus()) == 1) {
                return getRobotById(id);
            }
            Robot updatedRobot = findRobotOrThrow(id);
            if (request.getOrderId().equals(updatedRobot.getCurrentOrderId())
                    && request.getTargetStatus() == updatedRobot.getStatus()) {
                return RobotResponse.fromEntity(updatedRobot);
            }
            throw new RobotClaimConflictException(
                    "Robot " + id + " already holds order " + request.getOrderId()
                            + " in an incompatible state");
        }

        int claimed = robotRepository.claimForReassignment(
                id,
                request.getOrderId(),
                request.getTargetStatus(),
                RobotStatus.IDLE,
                request.getRequiredBattery(),
                request.getExpectedX(),
                request.getExpectedY());
        if (claimed != 1) {
            Robot updatedRobot = findRobotOrThrow(id);
            if (request.getOrderId().equals(updatedRobot.getCurrentOrderId())
                    && request.getTargetStatus() == updatedRobot.getStatus()) {
                return RobotResponse.fromEntity(updatedRobot);
            }
            throw new RobotClaimConflictException(
                    "Robot " + id + " is no longer eligible for reassignment");
        }
        return getRobotById(id);
    }

    @Transactional
    public RobotResponse clearOrderIfAssigned(Long id, Long expectedOrderId) {
        findRobotOrThrow(id);
        if (robotRepository.clearOrderIfAssigned(id, expectedOrderId) != 1) {
            throw new RobotClaimConflictException(
                    "Robot " + id + " is not assigned to order " + expectedOrderId);
        }
        return getRobotById(id);
    }

    @Transactional
    public RobotResponse releaseReassignmentClaim(
            Long id,
            Long orderId,
            RobotStatus expectedStatus) {
        findRobotOrThrow(id);
        if (robotRepository.releaseReassignmentClaim(
                id, orderId, expectedStatus, RobotStatus.IDLE) != 1) {
            throw new RobotClaimConflictException(
                    "Robot " + id + " no longer holds reassignment claim for order " + orderId);
        }
        return getRobotById(id);
    }

    public void deleteRobot(Long id) {
        if (!robotRepository.existsById(id)) {
            throw new RobotNotFoundException(id);
        }
        robotRepository.deleteById(id);
    }

    // Shared lookup used by every method above
    private Robot findRobotOrThrow(Long id) {
        return robotRepository.findById(id)
                .orElseThrow(() -> new RobotNotFoundException(id));
    }

}
