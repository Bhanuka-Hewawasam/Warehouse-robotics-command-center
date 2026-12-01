package com.warehouse.order.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class RobotStateResponse {

    public static final String MOVING = "MOVING";
    public static final String DELIVERING = "DELIVERING";
    public static final String CHARGING = "CHARGING";
    public static final String IDLE = "IDLE";

    @JsonProperty("xPos")
    @JsonAlias({"xPos", "xpos"})
    private Integer xPos;

    @JsonProperty("yPos")
    @JsonAlias({"yPos", "ypos"})
    private Integer yPos;

    private String status;
    private Long currentOrderId;

    public Integer getXPos() {
        return xPos;
    }

    public void setXPos(Integer xPos) {
        this.xPos = xPos;
    }

    public Integer getYPos() {
        return yPos;
    }

    public void setYPos(Integer yPos) {
        this.yPos = yPos;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getCurrentOrderId() {
        return currentOrderId;
    }

    public void setCurrentOrderId(Long currentOrderId) {
        this.currentOrderId = currentOrderId;
    }
}