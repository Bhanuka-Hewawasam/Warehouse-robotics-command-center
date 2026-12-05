package com.warehouse.robot.messaging;

import com.warehouse.robot.dto.BatteryLowEvent;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class RabbitTemplateBatteryLowEventSender implements BatteryLowEventSender {

    private final RabbitTemplate rabbitTemplate;

    public RabbitTemplateBatteryLowEventSender(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void send(String exchangeName, String routingKey, BatteryLowEvent event) {
        rabbitTemplate.convertAndSend(exchangeName, routingKey, event);
    }
}
