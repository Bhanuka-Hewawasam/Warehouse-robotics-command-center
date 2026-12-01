package com.warehouse.robot.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public class RobotMovementRequest {

    @NotNull(message = "targetX is required")
    @Min(value = 0, message = "targetX must be zero or greater")
    private Integer targetX;

    @NotNull(message = "targetY is required")
    @Min(value = 0, message = "targetY must be zero or greater")
    private Integer targetY;

    public Integer getTargetX() {
        return targetX;
    }

    public void setTargetX(Integer targetX) {
        this.targetX = targetX;
    }

    public Integer getTargetY() {
        return targetY;
    }

    public void setTargetY(Integer targetY) {
        this.targetY = targetY;
    }
}
