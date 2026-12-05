package com.warehouse.robot.messaging;

import com.warehouse.robot.config.RabbitMqConfig;
import com.warehouse.robot.dto.BatteryLowEvent;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class BatteryLowEventPublisher {

    private final BatteryLowEventSender eventSender;

    public BatteryLowEventPublisher(BatteryLowEventSender eventSender) {
        this.eventSender = eventSender;
    }

    public void publishBatteryLow(Long robotId, Long orderId, Integer batteryLevel) {
        BatteryLowEvent event = new BatteryLowEvent(
                UUID.randomUUID().toString(),
                robotId,
                orderId,
                batteryLevel,
                Instant.now());

        eventSender.send(
                RabbitMqConfig.EXCHANGE_NAME,
                RabbitMqConfig.BATTERY_LOW_ROUTING_KEY,
                event);
    }
}
