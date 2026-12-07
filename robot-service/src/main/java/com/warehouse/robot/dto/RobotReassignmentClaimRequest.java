package com.warehouse.robot.dto;

import com.warehouse.robot.entity.RobotStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public class RobotReassignmentClaimRequest {

    @NotNull
    @Positive
    private Long orderId;

    @NotNull
    @PositiveOrZero
    private Integer requiredBattery;

    @NotNull
    @PositiveOrZero
    private Integer expectedX;

    @NotNull
    @PositiveOrZero
    private Integer expectedY;

    @NotNull
    private RobotStatus targetStatus;

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Integer getRequiredBattery() {
        return requiredBattery;
    }

    public void setRequiredBattery(Integer requiredBattery) {
        this.requiredBattery = requiredBattery;
    }

    public Integer getExpectedX() {
        return expectedX;
    }

    public void setExpectedX(Integer expectedX) {
        this.expectedX = expectedX;
    }

    public Integer getExpectedY() {
        return expectedY;
    }

    public void setExpectedY(Integer expectedY) {
        this.expectedY = expectedY;
    }

    public RobotStatus getTargetStatus() {
        return targetStatus;
    }

    public void setTargetStatus(RobotStatus targetStatus) {
        this.targetStatus = targetStatus;
    }
}
