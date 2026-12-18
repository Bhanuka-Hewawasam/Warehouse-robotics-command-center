package com.warehouse.notification.messaging;

import com.warehouse.notification.config.RabbitMqConfig;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ConfirmingParkingMessageRecovererTest {

    @Test
    void preservesRawMessageAndReturnsOnlyAfterParkingPublishIsConfirmed() throws Exception {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(3);
            correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbitTemplate).send(
                eq(""),
                eq(RabbitMqConfig.PARKING_QUEUE_NAME),
                any(Message.class),
                any(CorrelationData.class));
        ConfirmingParkingMessageRecoverer recoverer = new ConfirmingParkingMessageRecoverer(rabbitTemplate);
        MessageProperties properties = new MessageProperties();
        properties.setHeader("__TypeId__", "untrusted.class.Name");
        Message original = new Message("{\"raw\":true}".getBytes(StandardCharsets.UTF_8), properties);

        recoverer.recover(original, new IllegalArgumentException("Invalid event"));

        var messageCaptor = org.mockito.ArgumentCaptor.forClass(Message.class);
        verify(rabbitTemplate).send(
                eq(""),
                eq(RabbitMqConfig.PARKING_QUEUE_NAME),
                messageCaptor.capture(),
                any(CorrelationData.class));
        Message parked = messageCaptor.getValue();
        assertArrayEquals(original.getBody(), parked.getBody());
        assertEquals("untrusted.class.Name", parked.getMessageProperties().getHeaders().get("__TypeId__"));
        assertEquals("Invalid event",
                parked.getMessageProperties().getHeaders().get("notification-failure-reason"));
        assertEquals(MessageDeliveryMode.PERSISTENT, parked.getMessageProperties().getDeliveryMode());
        assertEquals(true, parked.getMessageProperties().getHeaders().containsKey("notification-failed-at"));
    }

    @Test
    void propagatesNegativePublisherConfirmationSoOriginalIsNotAcknowledged() throws Exception {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(3);
            correlationData.getFuture().complete(new CorrelationData.Confirm(false, "broker nack"));
            return null;
        }).when(rabbitTemplate).send(
                eq(""),
                eq(RabbitMqConfig.PARKING_QUEUE_NAME),
                any(Message.class),
                any(CorrelationData.class));
        ConfirmingParkingMessageRecoverer recoverer = new ConfirmingParkingMessageRecoverer(rabbitTemplate);
        Message original = new Message(new byte[]{1}, new MessageProperties());

        assertThrows(IllegalStateException.class,
                () -> recoverer.recover(original, new IllegalStateException("temporary failure")));
        verify(rabbitTemplate).send(
                eq(""),
                eq(RabbitMqConfig.PARKING_QUEUE_NAME),
                any(Message.class),
                any(CorrelationData.class));
    }

    @Test
    void propagatesReturnedParkingMessageSoOriginalIsNotAcknowledged() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(3);
            correlationData.setReturned(new ReturnedMessage(
                    invocation.getArgument(2),
                    312,
                    "NO_ROUTE",
                    "",
                    RabbitMqConfig.PARKING_QUEUE_NAME));
            correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbitTemplate).send(
                eq(""),
                eq(RabbitMqConfig.PARKING_QUEUE_NAME),
                any(Message.class),
                any(CorrelationData.class));
        ConfirmingParkingMessageRecoverer recoverer = new ConfirmingParkingMessageRecoverer(rabbitTemplate);
        Message original = new Message(new byte[]{1}, new MessageProperties());

        assertThrows(IllegalStateException.class,
                () -> recoverer.recover(original, new IllegalStateException("temporary failure")));
    }

    @Test
    void propagatesParkingPublishFailures() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("broker unavailable"))
                .when(rabbitTemplate)
                .send(eq(""), eq(RabbitMqConfig.PARKING_QUEUE_NAME), any(Message.class), any(CorrelationData.class));
        ConfirmingParkingMessageRecoverer recoverer = new ConfirmingParkingMessageRecoverer(rabbitTemplate);
        Message original = new Message(new byte[]{1}, new MessageProperties());

        assertThrows(IllegalStateException.class,
                () -> recoverer.recover(original, new IllegalStateException("temporary failure")));
    }
}
