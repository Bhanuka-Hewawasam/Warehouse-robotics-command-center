package com.warehouse.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.warehouse.order.dto.OrderReassignedEvent;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderEventOutbox;
import com.warehouse.order.entity.OrderEventOutboxStatus;
import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStage;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderEventOutboxRepository;
import com.warehouse.order.repository.OrderReassignmentJobRepository;
import com.warehouse.order.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest(properties = "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OrderReassignmentOutboxTransactionTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderReassignmentJobRepository jobRepository;

    @Autowired
    private OrderEventOutboxRepository outboxRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private OrderReassignmentCompletionService completionService;

    @BeforeEach
    void setUp() {
        completionService = new OrderReassignmentCompletionService(
                orderRepository,
                jobRepository,
                outboxRepository,
                objectMapper,
                transactionManager);
    }

    @Test
    void completesJobAndCreatesOneOutboxEventInSameTransaction() throws Exception {
        OrderReassignmentJob job = createProcessingJob();

        assertTrue(completionService.complete(job));

        OrderReassignmentJob completedJob = jobRepository.findById(job.getId()).orElseThrow();
        OrderEventOutbox outbox = outboxRepository.findBySourceJobId(job.getId()).orElseThrow();
        assertEquals(OrderReassignmentJobStatus.COMPLETED, completedJob.getStatus());
        assertEquals(OrderReassignmentJobStage.OLD_ROBOT_CLEARED, completedJob.getStage());

        OrderReassignedEvent event =
                objectMapper.readValue(outbox.getPayload(), OrderReassignedEvent.class);
        assertEquals(OrderEventOutboxStatus.PENDING, outbox.getStatus());
        assertEquals(job.getId(), outbox.getSourceJobId());
        assertNotEquals(job.getEventId(), event.getEventId());
        assertEquals(job.getOrderId(), event.getOrderId());
        assertEquals(7L, event.getOldRobotId());
        assertEquals(8L, event.getNewRobotId());
        assertEquals(OrderStatus.IN_PROGRESS, event.getOrderStatus());
    }

    @Test
    void rollsBackJobCompletionWhenUniqueSourceJobConstraintRejectsOutbox() {
        OrderReassignmentJob job = createProcessingJob();
        outboxRepository.saveAndFlush(new OrderEventOutbox(
                UUID.randomUUID().toString(),
                job.getId(),
                "OrderReassignedEvent",
                "{}",
                LocalDateTime.now()));

        assertThrows(DataIntegrityViolationException.class, () -> completionService.complete(job));

        OrderReassignmentJob unchangedJob = jobRepository.findById(job.getId()).orElseThrow();
        assertEquals(OrderReassignmentJobStatus.PROCESSING, unchangedJob.getStatus());
        assertEquals(OrderReassignmentJobStage.ORDER_UPDATED, unchangedJob.getStage());
        assertEquals(OrderEventOutboxStatus.PENDING,
                outboxRepository.findBySourceJobId(job.getId()).orElseThrow().getStatus());
    }

    @Test
    void onlyOneConcurrentPublisherClaimsTheSameDueOutboxRow() throws Exception {
        OrderEventOutbox outbox = outboxRepository.saveAndFlush(new OrderEventOutbox(
                UUID.randomUUID().toString(),
                999L,
                "OrderReassignedEvent",
                "{}",
                LocalDateTime.now().minusMinutes(1)));
        LocalDateTime claimTime = LocalDateTime.now();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            List<Future<Integer>> claims = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                String leaseToken = UUID.randomUUID().toString();
                claims.add(executor.submit(() -> {
                    start.await();
                    return outboxRepository.claimDueEvent(
                            outbox.getId(),
                            OrderEventOutboxStatus.PENDING,
                            claimTime,
                            claimTime.plusSeconds(60),
                            leaseToken);
                }));
            }
            start.countDown();

            assertEquals(1, claims.get(0).get() + claims.get(1).get());
            OrderEventOutbox claimed = outboxRepository.findById(outbox.getId()).orElseThrow();
            assertEquals(1, claimed.getAttemptCount());
        } finally {
            executor.shutdownNow();
        }
    }

    private OrderReassignmentJob createProcessingJob() {
        Order order = new Order("Customer", "Item", 2, 1, 5, 4);
        order.setAssignedRobotId(8L);
        order.setStatus(OrderStatus.IN_PROGRESS);
        order = orderRepository.saveAndFlush(order);

        OrderReassignmentJob job = jobRepository.saveAndFlush(new OrderReassignmentJob(
                "battery-event-" + UUID.randomUUID(),
                order.getId(),
                7L,
                14,
                Instant.parse("2026-12-08T00:00:00Z")));
        LocalDateTime claimTime = LocalDateTime.now().plusSeconds(1);
        String leaseToken = UUID.randomUUID().toString();
        assertEquals(1, jobRepository.claimDueJob(
                job.getId(),
                OrderReassignmentJobStatus.PENDING,
                OrderReassignmentJobStatus.PROCESSING,
                claimTime,
                claimTime.plusSeconds(60),
                leaseToken));
        assertEquals(1, jobRepository.updateProgress(
                job.getId(),
                OrderReassignmentJobStatus.PROCESSING,
                leaseToken,
                OrderReassignmentJobStage.ORDER_UPDATED,
                8L,
                claimTime));
        return jobRepository.findById(job.getId()).orElseThrow();
    }
}
