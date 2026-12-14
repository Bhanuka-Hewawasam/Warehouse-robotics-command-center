package com.warehouse.order.dto;

import com.warehouse.order.entity.OrderStatus;

import java.time.Instant;

public class OrderReassignedEvent {

    private String eventId;
    private Long orderId;
    private Long oldRobotId;
    private Long newRobotId;
    private OrderStatus orderStatus;
    private Instant occurredAt;

    public OrderReassignedEvent() {
    }

    public OrderReassignedEvent(
            String eventId,
            Long orderId,
            Long oldRobotId,
            Long newRobotId,
            OrderStatus orderStatus,
            Instant occurredAt) {
        this.eventId = eventId;
        this.orderId = orderId;
        this.oldRobotId = oldRobotId;
        this.newRobotId = newRobotId;
        this.orderStatus = orderStatus;
        this.occurredAt = occurredAt;
    }

    public String getEventId() {
        return eventId;
    }

    public Long getOrderId() {
        return orderId;
    }

    public Long getOldRobotId() {
        return oldRobotId;
    }

    public Long getNewRobotId() {
        return newRobotId;
    }

    public OrderStatus getOrderStatus() {
        return orderStatus;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
