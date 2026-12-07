package com.warehouse.order.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "order_reassignment_jobs",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_order_reassignment_job_event_id",
                columnNames = "event_id"))
public class OrderReassignmentJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, length = 100)
    private String eventId;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "old_robot_id", nullable = false)
    private Long oldRobotId;

    @Column(name = "battery_level", nullable = false)
    private Integer batteryLevel;

    @Column(name = "event_occurred_at", nullable = false)
    private Instant eventOccurredAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderReassignmentJobStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, columnDefinition = "varchar(32) default 'READY'")
    private OrderReassignmentJobStage stage;

    @Column(name = "candidate_robot_id")
    private Long candidateRobotId;

    @Column(name = "attempt_count", nullable = false)
    private Integer attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "lease_token", length = 36)
    private String leaseToken;

    @Column(name = "last_error", length = 2000)
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected OrderReassignmentJob() {
    }

    public OrderReassignmentJob(
            String eventId,
            Long orderId,
            Long oldRobotId,
            Integer batteryLevel,
            Instant eventOccurredAt) {
        this.eventId = eventId;
        this.orderId = orderId;
        this.oldRobotId = oldRobotId;
        this.batteryLevel = batteryLevel;
        this.eventOccurredAt = eventOccurredAt;
        this.status = OrderReassignmentJobStatus.PENDING;
        this.stage = OrderReassignmentJobStage.READY;
        this.attemptCount = 0;
        this.nextAttemptAt = LocalDateTime.now();
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (nextAttemptAt == null) {
            nextAttemptAt = now;
        }
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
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

    public Integer getBatteryLevel() {
        return batteryLevel;
    }

    public Instant getEventOccurredAt() {
        return eventOccurredAt;
    }

    public OrderReassignmentJobStatus getStatus() {
        return status;
    }

    public OrderReassignmentJobStage getStage() {
        return stage;
    }

    public void setStage(OrderReassignmentJobStage stage) {
        this.stage = stage;
    }

    public Long getCandidateRobotId() {
        return candidateRobotId;
    }

    public void setCandidateRobotId(Long candidateRobotId) {
        this.candidateRobotId = candidateRobotId;
    }

    public LocalDateTime getLeaseUntil() {
        return leaseUntil;
    }

    public String getLeaseToken() {
        return leaseToken;
    }

    public void setStatus(OrderReassignmentJobStatus status) {
        this.status = status;
    }

    public Integer getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(Integer attemptCount) {
        this.attemptCount = attemptCount;
    }

    public LocalDateTime getNextAttemptAt() {
        return nextAttemptAt;
    }

    public void setNextAttemptAt(LocalDateTime nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
