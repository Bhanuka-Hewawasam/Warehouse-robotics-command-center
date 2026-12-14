package com.warehouse.order.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.warehouse.order.dto.OrderReassignedEvent;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderEventOutbox;
import com.warehouse.order.entity.OrderEventOutboxStatus;
import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStage;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import com.warehouse.order.repository.OrderEventOutboxRepository;
import com.warehouse.order.repository.OrderReassignmentJobRepository;
import com.warehouse.order.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderReassignmentCompletionService {

    private static final String EVENT_TYPE = "OrderReassignedEvent";

    private final OrderRepository orderRepository;
    private final OrderReassignmentJobRepository jobRepository;
    private final OrderEventOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public OrderReassignmentCompletionService(
            OrderRepository orderRepository,
            OrderReassignmentJobRepository jobRepository,
            OrderEventOutboxRepository outboxRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.orderRepository = orderRepository;
        this.jobRepository = jobRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public boolean complete(OrderReassignmentJob job) {
        return transactionTemplate.execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            Optional<Order> orderResult = orderRepository.findByIdForUpdate(job.getOrderId());
            if (orderResult.isEmpty()
                    || !Objects.equals(job.getCandidateRobotId(), orderResult.get().getAssignedRobotId())) {
                boolean markedStale = jobRepository.finishJob(
                        job.getId(),
                        OrderReassignmentJobStatus.PROCESSING,
                        OrderReassignmentJobStatus.STALE,
                        job.getLeaseToken(),
                        now) == 1;
                if (markedStale) {
                    job.setStatus(OrderReassignmentJobStatus.STALE);
                }
                return false;
            }

            if (jobRepository.updateProgress(
                    job.getId(),
                    OrderReassignmentJobStatus.PROCESSING,
                    job.getLeaseToken(),
                    OrderReassignmentJobStage.OLD_ROBOT_CLEARED,
                    job.getCandidateRobotId(),
                    now) != 1) {
                return false;
            }

            OrderReassignedEvent event = new OrderReassignedEvent(
                    UUID.randomUUID().toString(),
                    orderResult.get().getId(),
                    job.getOldRobotId(),
                    job.getCandidateRobotId(),
                    orderResult.get().getStatus(),
                    Instant.now());
            String payload = serialize(event);
            outboxRepository.saveAndFlush(new OrderEventOutbox(
                    event.getEventId(),
                    job.getId(),
                    EVENT_TYPE,
                    payload,
                    now));

            if (jobRepository.finishJob(
                    job.getId(),
                    OrderReassignmentJobStatus.PROCESSING,
                    OrderReassignmentJobStatus.COMPLETED,
                    job.getLeaseToken(),
                    now) != 1) {
                throw new IllegalStateException(
                        "Could not complete reassignment job " + job.getId() + " while recording its outbox event");
            }

            job.setStage(OrderReassignmentJobStage.OLD_ROBOT_CLEARED);
            job.setStatus(OrderReassignmentJobStatus.COMPLETED);
            return true;
        });
    }

    private String serialize(OrderReassignedEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize OrderReassignedEvent", ex);
        }
    }
}
