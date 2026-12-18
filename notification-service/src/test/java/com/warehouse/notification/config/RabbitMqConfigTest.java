package com.warehouse.notification.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.warehouse.notification.dto.OrderReassignedEvent;
import com.warehouse.notification.messaging.InvalidOrderReassignedEventException;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.retry.RetryContext;
import org.springframework.retry.policy.SimpleRetryPolicy;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RabbitMqConfigTest {

    @Test
    void declaresTheExistingDurableQueueWithoutArgumentsAndKeepsItsBinding() {
        RabbitMqConfig config = new RabbitMqConfig();
        Queue queue = config.orderReassignedQueue();
        Binding binding = config.orderReassignedBinding(queue, config.warehouseEventsExchange());

        assertEquals("order.order-reassigned", queue.getName());
        assertTrue(queue.isDurable());
        assertFalse(queue.isExclusive());
        assertFalse(queue.isAutoDelete());
        assertTrue(queue.getArguments().isEmpty());
        assertEquals("warehouse.events", binding.getExchange());
        assertEquals("order.reassigned", binding.getRoutingKey());
    }

    @Test
    void declaresDurableUnboundParkingQueue() {
        Queue queue = new RabbitMqConfig().notificationParkingQueue();

        assertEquals("notification.order-reassigned.failed", queue.getName());
        assertTrue(queue.isDurable());
        assertTrue(queue.getArguments().isEmpty());
    }

    @Test
    void mapsOnlyTheStableEventTypeIdToTheLocalDto() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        MessageConverter converter = new RabbitMqConfig().notificationMessageConverter(objectMapper);
        String json = """
                {
                  "eventId": "c1aa82df-712a-4c8f-b10b-9600a5b932a1",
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

        Object converted = converter.fromMessage(message);

        OrderReassignedEvent event = assertInstanceOf(OrderReassignedEvent.class, converted);
        assertEquals("c1aa82df-712a-4c8f-b10b-9600a5b932a1", event.getEventId());
        assertEquals(42L, event.getOrderId());
        assertEquals("IN_PROGRESS", event.getOrderStatus());
    }

    @Test
    void retriesTransientErrorsAtMostFiveTimes() {
        SimpleRetryPolicy retryPolicy = new RabbitListenerConfig().notificationRetryPolicy();
        RetryContext context = retryPolicy.open(null);

        assertTrue(retryPolicy.canRetry(context));
        for (int attempt = 1; attempt <= 4; attempt++) {
            retryPolicy.registerThrowable(context, new IllegalStateException("database unavailable"));
            assertTrue(retryPolicy.canRetry(context));
        }

        retryPolicy.registerThrowable(context, new IllegalStateException("database unavailable"));
        assertFalse(retryPolicy.canRetry(context));
    }

    @Test
    void doesNotRetryPermanentInvalidEventErrors() {
        SimpleRetryPolicy retryPolicy = new RabbitListenerConfig().notificationRetryPolicy();
        RetryContext context = retryPolicy.open(null);

        retryPolicy.registerThrowable(context,
                new InvalidOrderReassignedEventException("invalid event"));

        assertFalse(retryPolicy.canRetry(context));
    }
}
