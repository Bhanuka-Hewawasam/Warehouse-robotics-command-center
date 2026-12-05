package com.warehouse.robot.messaging;

import com.warehouse.robot.dto.BatteryLowEvent;

public interface BatteryLowEventSender {

    void send(String exchangeName, String routingKey, BatteryLowEvent event);
}
