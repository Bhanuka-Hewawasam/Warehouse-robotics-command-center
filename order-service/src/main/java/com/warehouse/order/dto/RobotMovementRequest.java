package com.warehouse.order.dto;

public class RobotMovementRequest {

    private Integer targetX;
    private Integer targetY;

    public RobotMovementRequest() {
    }

    public RobotMovementRequest(Integer targetX, Integer targetY) {
        this.targetX = targetX;
        this.targetY = targetY;
    }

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
