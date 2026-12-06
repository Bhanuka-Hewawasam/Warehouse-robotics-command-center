package com.warehouse.order.repository;

import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;

public interface OrderReassignmentJobRepository extends JpaRepository<OrderReassignmentJob, Long> {

    boolean existsByEventId(String eventId);

    boolean existsByOrderIdAndStatusIn(
            Long orderId,
            Collection<OrderReassignmentJobStatus> statuses);
}
