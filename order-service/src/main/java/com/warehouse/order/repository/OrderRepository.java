package com.warehouse.order.repository;

import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA generates the implementation of this interface at runtime.
 * We only declare method signatures - Spring translates the method name into SQL.
 *
 * e.g. findByStatus(OrderStatus.PENDING) becomes:
 *      SELECT * FROM orders WHERE status = 'PENDING'
 */
public interface OrderRepository extends JpaRepository<Order, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select entity from Order entity where entity.id = :orderId")
    Optional<Order> findByIdForUpdate(@Param("orderId") Long orderId);

    // Used by the dashboard to show orders still waiting for a robot
    List<Order> findByStatus(OrderStatus status);

    // Used to look up every order currently carried by a specific robot
    List<Order> findByAssignedRobotId(Long robotId);

    // Used by the delivery simulation to find orders that are being processed
    List<Order> findByStatusIn(Collection<OrderStatus> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Order entity
            set entity.assignedRobotId = :newRobotId,
                entity.lastUpdated = :updatedAt
            where entity.id = :orderId
              and entity.assignedRobotId = :oldRobotId
              and entity.status in :activeStatuses
            """)
    int reassignRobotIfStillOwned(
            @Param("orderId") Long orderId,
            @Param("oldRobotId") Long oldRobotId,
            @Param("newRobotId") Long newRobotId,
            @Param("updatedAt") java.time.LocalDateTime updatedAt,
            @Param("activeStatuses") Collection<OrderStatus> activeStatuses);
}
