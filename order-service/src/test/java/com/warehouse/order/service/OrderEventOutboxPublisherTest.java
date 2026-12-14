package com.warehouse.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.warehouse.order.config.RabbitMqConfig;
import com.warehouse.order.dto.OrderReassignedEvent;
import com.warehouse.order.entity.OrderEventOutbox;
import com.warehouse.order.entity.OrderEventOutboxStatus;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderEventOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderEventOutboxPublisherTest {

    @Mock
    private OrderEventOutboxRepository outboxRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private OrderEventOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new OrderEventOutboxPublisher(outboxRepository, rabbitTemplate, objectMapper);
    }

    @Test
    void marksOutboxPublishedOnlyAfterBrokerConfirmation() throws Exception {
        OrderEventOutbox outbox = dueOutbox(1);
        stubDueOutbox(outbox);
        ArgumentCaptor<OrderReassignedEvent> eventCaptor =
                ArgumentCaptor.forClass(OrderReassignedEvent.class);
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(4);
            correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                eq(RabbitMqConfig.EXCHANGE_NAME),
                eq("order.reassigned"),
                eventCaptor.capture(),
                any(MessagePostProcessor.class),
                any(CorrelationData.class));

        publisher.publishDueEvents();

        assertEquals(outbox.getEventId(), eventCaptor.getValue().getEventId());
        verify(outboxRepository).markPublished(
                eq(outbox.getId()),
                eq(OrderEventOutboxStatus.PENDING),
                eq(OrderEventOutboxStatus.PUBLISHED),
                anyString(),
                any(LocalDateTime.class));
    }

    @Test
    void retriesAnUnroutableMessageWithoutMarkingItPublished() throws Exception {
        OrderEventOutbox outbox = dueOutbox(1);
        stubDueOutbox(outbox);
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(4);
            correlationData.setReturned(new ReturnedMessage(
                    new Message(new byte[0], new MessageProperties()),
                    312,
                    "NO_ROUTE",
                    RabbitMqConfig.EXCHANGE_NAME,
                    "order.reassigned"));
            correlationData.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                eq(RabbitMqConfig.EXCHANGE_NAME),
                eq("order.reassigned"),
                any(OrderReassignedEvent.class),
                any(MessagePostProcessor.class),
                any(CorrelationData.class));

        LocalDateTime beforePublish = LocalDateTime.now();
        publisher.publishDueEvents();

        ArgumentCaptor<LocalDateTime> nextAttemptCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(outboxRepository).recordAttemptFailure(
                eq(outbox.getId()),
                eq(OrderEventOutboxStatus.PENDING),
                eq(OrderEventOutboxStatus.PENDING),
                anyString(),
                nextAttemptCaptor.capture(),
                eq("RabbitMQ returned unroutable OrderReassignedEvent: NO_ROUTE"));
        long retryDelaySeconds = Duration.between(beforePublish, nextAttemptCaptor.getValue()).getSeconds();
        assertTrue(retryDelaySeconds >= 1 && retryDelaySeconds <= 3);
        org.mockito.Mockito.verify(outboxRepository, org.mockito.Mockito.never()).markPublished(
                any(), any(), any(), anyString(), any());
    }

    @Test
    void capsRetryBackoffAtFiveMinutes() throws Exception {
        OrderEventOutbox outbox = dueOutbox(9);
        stubDueOutbox(outbox);
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(4);
            correlationData.getFuture().complete(new CorrelationData.Confirm(false, "broker nack"));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                eq(RabbitMqConfig.EXCHANGE_NAME),
                eq("order.reassigned"),
                any(OrderReassignedEvent.class),
                any(MessagePostProcessor.class),
                any(CorrelationData.class));
        LocalDateTime beforePublish = LocalDateTime.now();

        publisher.publishDueEvents();

        ArgumentCaptor<LocalDateTime> nextAttemptCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(outboxRepository).recordAttemptFailure(
                eq(outbox.getId()),
                eq(OrderEventOutboxStatus.PENDING),
                eq(OrderEventOutboxStatus.PENDING),
                anyString(),
                nextAttemptCaptor.capture(),
                eq("RabbitMQ publisher confirm was negative: broker nack"));
        long retryDelaySeconds = Duration.between(beforePublish, nextAttemptCaptor.getValue()).getSeconds();
        assertTrue(retryDelaySeconds >= 299 && retryDelaySeconds <= 301);
    }

    @Test
    void marksOutboxFailedAfterTenthFailedAttempt() throws Exception {
        OrderEventOutbox outbox = dueOutbox(10);
        stubDueOutbox(outbox);
        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(4);
            correlationData.getFuture().complete(new CorrelationData.Confirm(false, "broker nack"));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                eq(RabbitMqConfig.EXCHANGE_NAME),
                eq("order.reassigned"),
                any(OrderReassignedEvent.class),
                any(MessagePostProcessor.class),
                any(CorrelationData.class));

        publisher.publishDueEvents();

        verify(outboxRepository).recordAttemptFailure(
                eq(outbox.getId()),
                eq(OrderEventOutboxStatus.PENDING),
                eq(OrderEventOutboxStatus.FAILED),
                anyString(),
                any(LocalDateTime.class),
                eq("RabbitMQ publisher confirm was negative: broker nack"));
    }

    private void stubDueOutbox(OrderEventOutbox outbox) {
        when(outboxRepository.findDueEventIds(
                eq(OrderEventOutboxStatus.PENDING), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(outbox.getId()));
        when(outboxRepository.claimDueEvent(
                eq(outbox.getId()),
                eq(OrderEventOutboxStatus.PENDING),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                anyString())).thenReturn(1);
        when(outboxRepository.findById(outbox.getId())).thenReturn(Optional.of(outbox));
    }

    private OrderEventOutbox dueOutbox(int attemptCount) throws Exception {
        String eventId = UUID.randomUUID().toString();
        OrderReassignedEvent event = new OrderReassignedEvent(
                eventId,
                42L,
                7L,
                8L,
                OrderStatus.IN_PROGRESS,
                Instant.parse("2026-12-08T00:00:00Z"));
        OrderEventOutbox outbox = new OrderEventOutbox(
                eventId,
                1L,
                "OrderReassignedEvent",
                objectMapper.writeValueAsString(event),
                LocalDateTime.now().minusMinutes(1));
        ReflectionTestUtils.setField(outbox, "id", 1L);
        ReflectionTestUtils.setField(outbox, "attemptCount", attemptCount);
        return outbox;
    }
}
