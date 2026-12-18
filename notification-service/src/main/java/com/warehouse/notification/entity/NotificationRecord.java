package com.warehouse.notification.entity;

import com.warehouse.notification.dto.OrderReassignedEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(
        name = "notification_record",
        indexes = @Index(name = "idx_notification_order_received", columnList = "order_id, received_at"))
public class NotificationRecord {

    @Id
    @Column(name = "event_id", nullable = false, length = 36)
    private String eventId;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "old_robot_id", nullable = false)
    private Long oldRobotId;

    @Column(name = "new_robot_id", nullable = false)
    private Long newRobotId;

    @Column(name = "order_status", nullable = false, length = 32)
    private String orderStatus;

    @Column(name = "event_occurred_at", nullable = false)
    private Instant eventOccurredAt;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    protected NotificationRecord() {
    }

    public NotificationRecord(OrderReassignedEvent event, Instant receivedAt) {
        this.eventId = event.getEventId();
        this.orderId = event.getOrderId();
        this.oldRobotId = event.getOldRobotId();
        this.newRobotId = event.getNewRobotId();
        this.orderStatus = event.getOrderStatus();
        this.eventOccurredAt = event.getOccurredAt();
        this.receivedAt = receivedAt;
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

    public String getOrderStatus() {
        return orderStatus;
    }

    public Instant getEventOccurredAt() {
        return eventOccurredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
