package com.warehouse.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.warehouse.order.config.RabbitMqConfig;
import com.warehouse.order.dto.OrderReassignedEvent;
import com.warehouse.order.entity.OrderEventOutbox;
import com.warehouse.order.entity.OrderEventOutboxStatus;
import com.warehouse.order.repository.OrderEventOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class OrderEventOutboxPublisher {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderEventOutboxPublisher.class);
    private static final String ROUTING_KEY = RabbitMqConfig.ORDER_REASSIGNED_ROUTING_KEY;
    private static final int BATCH_SIZE = 20;
    private static final int LEASE_SECONDS = 60;
    private static final int CONFIRM_TIMEOUT_SECONDS = 10;
    private static final int MAX_ATTEMPTS = 10;
    private static final int MAX_BACKOFF_SECONDS = 300;

    private final OrderEventOutboxRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    public OrderEventOutboxPublisher(
            OrderEventOutboxRepository outboxRepository,
            RabbitTemplate rabbitTemplate,
            ObjectMapper objectMapper) {
        this.outboxRepository = outboxRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 1000)
    public void publishDueEvents() {
        LocalDateTime now = LocalDateTime.now();
        List<Long> dueEventIds = outboxRepository.findDueEventIds(
                OrderEventOutboxStatus.PENDING,
                now,
                org.springframework.data.domain.PageRequest.of(0, BATCH_SIZE));

        for (Long eventId : dueEventIds) {
            publishIfClaimed(eventId);
        }
    }

    private void publishIfClaimed(Long outboxId) {
        LocalDateTime claimTime = LocalDateTime.now();
        String leaseToken = UUID.randomUUID().toString();
        int claimed = outboxRepository.claimDueEvent(
                outboxId,
                OrderEventOutboxStatus.PENDING,
                claimTime,
                claimTime.plusSeconds(LEASE_SECONDS),
                leaseToken);
        if (claimed != 1) {
            return;
        }

        OrderEventOutbox outbox = outboxRepository.findById(outboxId)
                .orElseThrow(() -> new IllegalStateException("Claimed outbox event " + outboxId + " was not found"));
        try {
            OrderReassignedEvent event = objectMapper.readValue(outbox.getPayload(), OrderReassignedEvent.class);
            CorrelationData correlationData = new CorrelationData(outbox.getEventId());
            rabbitTemplate.convertAndSend(
                    RabbitMqConfig.EXCHANGE_NAME,
                    ROUTING_KEY,
                    event,
                    this::setEventTypeHeader,
                    correlationData);

            CorrelationData.Confirm confirm = correlationData.getFuture()
                    .get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                throw new IllegalStateException("RabbitMQ publisher confirm was negative: " + confirm.getReason());
            }
            if (correlationData.getReturned() != null) {
                throw new IllegalStateException(
                        "RabbitMQ returned unroutable OrderReassignedEvent: "
                                + correlationData.getReturned().getReplyText());
            }

            int markedPublished = outboxRepository.markPublished(
                    outbox.getId(),
                    OrderEventOutboxStatus.PENDING,
                    OrderEventOutboxStatus.PUBLISHED,
                    leaseToken,
                    LocalDateTime.now());
            if (markedPublished != 1) {
                LOGGER.warn("Could not mark outbox event {} published because its lease is no longer current",
                        outbox.getEventId());
            } else {
                LOGGER.info("Published OrderReassignedEvent {}", outbox.getEventId());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            recordFailure(outbox, leaseToken, ex);
        } catch (Exception ex) {
            recordFailure(outbox, leaseToken, ex);
        }
    }

    private void recordFailure(OrderEventOutbox outbox, String leaseToken, Exception failure) {
        int attemptCount = outbox.getAttemptCount();
        boolean exhausted = attemptCount >= MAX_ATTEMPTS;
        OrderEventOutboxStatus newStatus = exhausted
                ? OrderEventOutboxStatus.FAILED
                : OrderEventOutboxStatus.PENDING;
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime nextAttemptAt = exhausted
                ? now
                : now.plusSeconds(backoffSeconds(attemptCount));
        String error = failure.getMessage() == null
                ? failure.getClass().getSimpleName()
                : failure.getMessage();
        if (error.length() > 2000) {
            error = error.substring(0, 2000);
        }

        int updated = outboxRepository.recordAttemptFailure(
                outbox.getId(),
                OrderEventOutboxStatus.PENDING,
                newStatus,
                leaseToken,
                nextAttemptAt,
                error);
        if (updated != 1) {
            LOGGER.warn("Could not record failed publication for outbox event {} because its lease is no longer current",
                    outbox.getEventId(), failure);
            return;
        }
        LOGGER.warn("OrderReassignedEvent {} publication attempt {} failed; status={} error={}",
                outbox.getEventId(), attemptCount, newStatus, error);
    }

    private long backoffSeconds(int attemptCount) {
        int exponent = Math.min(Math.max(0, attemptCount - 1), 8);
        return Math.min(2L << exponent, MAX_BACKOFF_SECONDS);
    }

    private Message setEventTypeHeader(Message message) {
        message.getMessageProperties().setHeader("__TypeId__", "order-reassigned-event");
        return message;
    }
}
