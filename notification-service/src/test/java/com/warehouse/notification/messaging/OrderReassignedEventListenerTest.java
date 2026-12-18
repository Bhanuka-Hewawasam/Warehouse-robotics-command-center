package com.warehouse.notification.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.warehouse.notification.config.RabbitMqConfig;
import com.warehouse.notification.dto.OrderReassignedEvent;
import com.warehouse.notification.service.NotificationRecordService;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderReassignedEventListenerTest {

    private static final AutoCloseable VALIDATOR_FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR =
            ((jakarta.validation.ValidatorFactory) VALIDATOR_FACTORY).getValidator();

    private final NotificationRecordService recordService = mock(NotificationRecordService.class);
    private final MessageConverter messageConverter =
            new RabbitMqConfig().notificationMessageConverter(
                    new ObjectMapper().registerModule(new JavaTimeModule()));
    private OrderReassignedEventListener listener;

    @BeforeEach
    void setUp() {
        listener = new OrderReassignedEventListener(messageConverter, VALIDATOR, recordService);
    }

    @AfterAll
    static void closeValidatorFactory() throws Exception {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void validatesAndRecordsAWellFormedEvent() {
        when(recordService.recordIfAbsent(any(OrderReassignedEvent.class))).thenReturn(true);

        listener.handle(message("""
                {
                  "eventId": "c1aa82df-712a-4c8f-b10b-9600a5b932a1",
                  "orderId": 42,
                  "oldRobotId": 7,
                  "newRobotId": 8,
                  "orderStatus": "IN_PROGRESS",
                  "occurredAt": "2026-12-05T00:00:00Z"
                }
                """, "order-reassigned-event"));

        verify(recordService).recordIfAbsent(any(OrderReassignedEvent.class));
    }

    @Test
    void parksUnsupportedTypeHeadersAsInvalidEvents() {
        assertThrows(InvalidOrderReassignedEventException.class,
                () -> listener.handle(message("{}", "java.lang.Runtime")));

        verifyNoInteractions(recordService);
    }

    @Test
    void parksMalformedJsonAsAnInvalidEvent() {
        assertThrows(InvalidOrderReassignedEventException.class,
                () -> listener.handle(message("{", "order-reassigned-event")));

        verifyNoInteractions(recordService);
    }

    @Test
    void parksEventsWithMissingRequiredFields() {
        assertThrows(InvalidOrderReassignedEventException.class,
                () -> listener.handle(message("""
                        {
                          "eventId": "c1aa82df-712a-4c8f-b10b-9600a5b932a1",
                          "orderId": 42
                        }
                        """, "order-reassigned-event")));

        verifyNoInteractions(recordService);
    }

    private Message message(String json, String typeId) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setHeader("__TypeId__", typeId);
        return new Message(json.getBytes(StandardCharsets.UTF_8), properties);
    }
}
