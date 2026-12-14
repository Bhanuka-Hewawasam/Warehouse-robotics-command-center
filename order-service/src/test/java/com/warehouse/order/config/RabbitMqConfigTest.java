package com.warehouse.order.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.warehouse.order.dto.BatteryLowEvent;
import com.warehouse.order.dto.OrderReassignedEvent;
import com.warehouse.order.entity.OrderStatus;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class RabbitMqConfigTest {

    @Test
    void deserializesRobotServiceTypeHeaderIntoOrderServiceEvent() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        MessageConverter converter = new RabbitMqConfig().rabbitMessageConverter(objectMapper);
        String json = """
                {
                  "eventId": "event-123",
                  "robotId": 7,
                  "orderId": 42,
                  "batteryLevel": 14,
                  "occurredAt": "2026-12-05T00:00:00Z"
                }
                """;
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", "com.warehouse.robot.dto.BatteryLowEvent");
        Message message = new Message(json.getBytes(StandardCharsets.UTF_8), properties);

        Object result = converter.fromMessage(message);

        BatteryLowEvent event = assertInstanceOf(BatteryLowEvent.class, result);
        assertEquals("event-123", event.getEventId());
        assertEquals(7L, event.getRobotId());
        assertEquals(42L, event.getOrderId());
        assertEquals(14, event.getBatteryLevel());
        assertEquals(Instant.parse("2026-12-05T00:00:00Z"), event.getOccurredAt());
    }

    @Test
    void convertsOrderReassignedEventWithStableTypeId() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        MessageConverter converter = new RabbitMqConfig().rabbitMessageConverter(objectMapper);
        String json = """
                {
                  "eventId": "event-456",
                  "orderId": 42,
                  "oldRobotId": 7,
                  "newRobotId": 8,
                  "orderStatus": "IN_PROGRESS",
                  "occurredAt": "2026-12-05T00:00:00Z"
                }
                """;
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", "order-reassigned-event");
        Message message = new Message(json.getBytes(StandardCharsets.UTF_8), properties);
        Object result = converter.fromMessage(message);

        OrderReassignedEvent converted = assertInstanceOf(OrderReassignedEvent.class, result);
        assertEquals("event-456", converted.getEventId());
        assertEquals(42L, converted.getOrderId());
        assertEquals(7L, converted.getOldRobotId());
        assertEquals(8L, converted.getNewRobotId());
        assertEquals(OrderStatus.IN_PROGRESS, converted.getOrderStatus());
        assertEquals(Instant.parse("2026-12-05T00:00:00Z"), converted.getOccurredAt());
    }

    @Test
    void declaresDurableOrderReassignedQueueAndBinding() {
        RabbitMqConfig config = new RabbitMqConfig();
        var queue = config.orderReassignedQueue();
        var binding = config.orderReassignedBinding(queue, config.warehouseEventsExchange());

        assertEquals("order.order-reassigned", queue.getName());
        org.junit.jupiter.api.Assertions.assertTrue(queue.isDurable());
        assertEquals("order.reassigned", binding.getRoutingKey());
    }
}
