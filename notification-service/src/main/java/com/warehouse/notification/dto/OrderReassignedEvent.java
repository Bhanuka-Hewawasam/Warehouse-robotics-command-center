package com.warehouse.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;

public class OrderReassignedEvent {

    @NotBlank
    private String eventId;

    @NotNull
    @Positive
    private Long orderId;

    @NotNull
    @Positive
    private Long oldRobotId;

    @NotNull
    @Positive
    private Long newRobotId;

    @NotBlank
    private String orderStatus;

    @NotNull
    private Instant occurredAt;

    public OrderReassignedEvent() {
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getOldRobotId() {
        return oldRobotId;
    }

    public void setOldRobotId(Long oldRobotId) {
        this.oldRobotId = oldRobotId;
    }

    public Long getNewRobotId() {
        return newRobotId;
    }

    public void setNewRobotId(Long newRobotId) {
        this.newRobotId = newRobotId;
    }

    public String getOrderStatus() {
        return orderStatus;
    }

    public void setOrderStatus(String orderStatus) {
        this.orderStatus = orderStatus;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }
}
