package com.warehouse.robot.dto;

import java.time.Instant;

public class BatteryLowEvent {

    private String eventId;
    private Long robotId;
    private Long orderId;
    private Integer batteryLevel;
    private Instant occurredAt;

    public BatteryLowEvent() {
    }

    public BatteryLowEvent(
            String eventId,
            Long robotId,
            Long orderId,
            Integer batteryLevel,
            Instant occurredAt) {
        this.eventId = eventId;
        this.robotId = robotId;
        this.orderId = orderId;
        this.batteryLevel = batteryLevel;
        this.occurredAt = occurredAt;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public Long getRobotId() {
        return robotId;
    }

    public void setRobotId(Long robotId) {
        this.robotId = robotId;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Integer getBatteryLevel() {
        return batteryLevel;
    }

    public void setBatteryLevel(Integer batteryLevel) {
        this.batteryLevel = batteryLevel;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }
}
