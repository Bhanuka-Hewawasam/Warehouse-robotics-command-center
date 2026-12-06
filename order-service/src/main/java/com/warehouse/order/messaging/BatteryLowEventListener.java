package com.warehouse.order.messaging;

import com.warehouse.order.config.RabbitMqConfig;
import com.warehouse.order.dto.BatteryLowEvent;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderRepository;
import com.warehouse.order.service.OrderReassignmentJobService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

@Component
public class BatteryLowEventListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(BatteryLowEventListener.class);
    private static final List<OrderStatus> ACTIVE_STATUSES =
            List.of(OrderStatus.ASSIGNED, OrderStatus.IN_PROGRESS);

    private final OrderRepository orderRepository;
    private final OrderReassignmentJobService reassignmentJobService;

    public BatteryLowEventListener(
            OrderRepository orderRepository,
            OrderReassignmentJobService reassignmentJobService) {
        this.orderRepository = orderRepository;
        this.reassignmentJobService = reassignmentJobService;
    }

    @RabbitListener(queues = RabbitMqConfig.BATTERY_LOW_QUEUE_NAME)
    public void handleBatteryLowEvent(BatteryLowEvent event) {
        if (!isValid(event)) {
            LOGGER.warn("Ignoring invalid BatteryLowEvent");
            return;
        }

        Order activeOrder = orderRepository.findByAssignedRobotId(event.getRobotId())
                .stream()
                .filter(order -> Objects.equals(order.getId(), event.getOrderId()))
                .filter(order -> ACTIVE_STATUSES.contains(order.getStatus()))
                .findFirst()
                .orElse(null);

        if (activeOrder == null) {
            LOGGER.warn("BatteryLowEvent {} has no active order {} assigned to robot {}",
                    event.getEventId(), event.getOrderId(), event.getRobotId());
            return;
        }

        reassignmentJobService.enqueue(event);
        LOGGER.info("BatteryLowEvent {} received: robot {} has battery {}% and active order {} ({})",
                event.getEventId(),
                event.getRobotId(),
                event.getBatteryLevel(),
                activeOrder.getId(),
                activeOrder.getStatus());
    }

    private boolean isValid(BatteryLowEvent event) {
        return event != null
                && event.getEventId() != null
                && !event.getEventId().isBlank()
                && event.getRobotId() != null
                && event.getOrderId() != null
                && event.getBatteryLevel() != null
                && event.getBatteryLevel() >= 0
                && event.getBatteryLevel() < 15
                && event.getOccurredAt() != null;
    }
}
