package com.warehouse.robot.messaging;

import com.warehouse.robot.config.RabbitMqConfig;
import com.warehouse.robot.dto.BatteryLowEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class BatteryLowEventPublisherTest {

    @Mock
    private BatteryLowEventSender eventSender;

    @Test
    void publishesBatteryLowEventWithUniqueIdAndEventDetails() {
        BatteryLowEventPublisher publisher = new BatteryLowEventPublisher(eventSender);
        ArgumentCaptor<BatteryLowEvent> eventCaptor = ArgumentCaptor.forClass(BatteryLowEvent.class);

        publisher.publishBatteryLow(7L, 42L, 14);

        verify(eventSender).send(
                org.mockito.ArgumentMatchers.eq(RabbitMqConfig.EXCHANGE_NAME),
                org.mockito.ArgumentMatchers.eq(RabbitMqConfig.BATTERY_LOW_ROUTING_KEY),
                eventCaptor.capture());
        BatteryLowEvent event = eventCaptor.getValue();

        assertTrue(isUuid(event.getEventId()));
        assertEquals(7L, event.getRobotId());
        assertEquals(42L, event.getOrderId());
        assertEquals(14, event.getBatteryLevel());
        assertNotNull(event.getOccurredAt());
    }

    @Test
    void generatesDifferentEventIdsForSeparateEvents() {
        BatteryLowEventPublisher publisher = new BatteryLowEventPublisher(eventSender);
        ArgumentCaptor<BatteryLowEvent> eventCaptor = ArgumentCaptor.forClass(BatteryLowEvent.class);

        publisher.publishBatteryLow(7L, 42L, 14);
        publisher.publishBatteryLow(8L, 43L, 13);

        verify(eventSender, times(2)).send(
                org.mockito.ArgumentMatchers.eq(RabbitMqConfig.EXCHANGE_NAME),
                org.mockito.ArgumentMatchers.eq(RabbitMqConfig.BATTERY_LOW_ROUTING_KEY),
                eventCaptor.capture());

        assertNotEquals(
                eventCaptor.getAllValues().get(0).getEventId(),
                eventCaptor.getAllValues().get(1).getEventId());
    }

    private boolean isUuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
