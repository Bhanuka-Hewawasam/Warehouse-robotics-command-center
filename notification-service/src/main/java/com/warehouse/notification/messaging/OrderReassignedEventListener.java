package com.warehouse.notification.messaging;

import com.warehouse.notification.config.RabbitMqConfig;
import com.warehouse.notification.dto.OrderReassignedEvent;
import com.warehouse.notification.service.NotificationRecordService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class OrderReassignedEventListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderReassignedEventListener.class);

    private final MessageConverter messageConverter;
    private final Validator validator;
    private final NotificationRecordService recordService;

    public OrderReassignedEventListener(
            MessageConverter notificationMessageConverter,
            Validator validator,
            NotificationRecordService recordService) {
        this.messageConverter = notificationMessageConverter;
        this.validator = validator;
        this.recordService = recordService;
    }

    @RabbitListener(
            queues = RabbitMqConfig.ORDER_REASSIGNED_QUEUE_NAME,
            containerFactory = "notificationListenerContainerFactory")
    public void handle(Message message) {
        Object typeId = message.getMessageProperties().getHeaders().get("__TypeId__");
        if (!RabbitMqConfig.ORDER_REASSIGNED_TYPE_ID.equals(typeId)) {
            throw new InvalidOrderReassignedEventException("Unsupported OrderReassignedEvent type header");
        }

        OrderReassignedEvent event;
        try {
            Object converted = messageConverter.fromMessage(message);
            if (!(converted instanceof OrderReassignedEvent reassignedEvent)) {
                throw new InvalidOrderReassignedEventException("Message did not map to OrderReassignedEvent");
            }
            event = reassignedEvent;
        } catch (MessageConversionException ex) {
            throw new InvalidOrderReassignedEventException("Could not deserialize OrderReassignedEvent JSON", ex);
        }

        Set<ConstraintViolation<OrderReassignedEvent>> violations = validator.validate(event);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(violation -> violation.getPropertyPath() + " " + violation.getMessage())
                    .collect(Collectors.joining(", "));
            throw new InvalidOrderReassignedEventException("Invalid OrderReassignedEvent: " + details);
        }
        try {
            UUID.fromString(event.getEventId());
        } catch (IllegalArgumentException ex) {
            throw new InvalidOrderReassignedEventException("OrderReassignedEvent eventId is not a UUID", ex);
        }

        boolean recorded = recordService.recordIfAbsent(event);
        if (recorded) {
            LOGGER.info("Persisted OrderReassignedEvent {} for order {}",
                    event.getEventId(), event.getOrderId());
        } else {
            LOGGER.info("Acknowledging duplicate OrderReassignedEvent {}", event.getEventId());
        }
    }
}
