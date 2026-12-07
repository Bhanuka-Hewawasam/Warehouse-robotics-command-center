package com.warehouse.robot.repository;

import com.warehouse.robot.entity.Robot;
import com.warehouse.robot.entity.RobotStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Spring Data JPA generates the implementation of this interface at runtime.
 * We only declare method signatures - Spring translates the method name into SQL.
 *
 * e.g. findByStatus(RobotStatus.IDLE) becomes:
 *      SELECT * FROM robots WHERE status = 'IDLE'
 */
public interface RobotRepository extends JpaRepository<Robot, Long> {

    // Used by the reassignment logic to find an available robot
    List<Robot> findByStatus(RobotStatus status);

    // Used to check if a robot name is already taken before creating a new one
    boolean existsByName(String name);

    // Used by the battery-drain scheduler to find robots that need attention
    List<Robot> findByBatteryLevelLessThan(Integer batteryLevel);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Robot robot
            set robot.currentOrderId = :orderId,
                robot.status = :targetStatus
            where robot.id = :robotId
              and robot.status = :idleStatus
              and robot.currentOrderId is null
              and robot.batteryLevel >= :requiredBattery
              and robot.xPos = :expectedX
              and robot.yPos = :expectedY
            """)
    int claimForReassignment(
            @Param("robotId") Long robotId,
            @Param("orderId") Long orderId,
            @Param("targetStatus") RobotStatus targetStatus,
            @Param("idleStatus") RobotStatus idleStatus,
            @Param("requiredBattery") Integer requiredBattery,
            @Param("expectedX") Integer expectedX,
            @Param("expectedY") Integer expectedY);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Robot robot
            set robot.status = :targetStatus
            where robot.id = :robotId
              and robot.currentOrderId = :orderId
              and robot.status = :expectedStatus
            """)
    int updateReassignmentStatus(
            @Param("robotId") Long robotId,
            @Param("orderId") Long orderId,
            @Param("expectedStatus") RobotStatus expectedStatus,
            @Param("targetStatus") RobotStatus targetStatus);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Robot robot
            set robot.currentOrderId = :orderId,
                robot.status = :movingStatus
            where robot.id = :robotId
              and robot.status = :idleStatus
              and robot.currentOrderId is null
            """)
    int assignIfIdle(
            @Param("robotId") Long robotId,
            @Param("orderId") Long orderId,
            @Param("idleStatus") RobotStatus idleStatus,
            @Param("movingStatus") RobotStatus movingStatus);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Robot robot
            set robot.currentOrderId = null
            where robot.id = :robotId
              and robot.currentOrderId = :orderId
            """)
    int clearOrderIfAssigned(
            @Param("robotId") Long robotId,
            @Param("orderId") Long orderId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Robot robot
            set robot.currentOrderId = null,
                robot.status = :idleStatus
            where robot.id = :robotId
              and robot.currentOrderId = :orderId
              and robot.status = :expectedStatus
            """)
    int releaseReassignmentClaim(
            @Param("robotId") Long robotId,
            @Param("orderId") Long orderId,
            @Param("expectedStatus") RobotStatus expectedStatus,
            @Param("idleStatus") RobotStatus idleStatus);
}
