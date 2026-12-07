package com.warehouse.order.repository;

import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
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

@DataJpaTest(properties = "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OrderReassignmentJobRepositoryTest {

    @Autowired
    private OrderReassignmentJobRepository jobRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Test
    void compareAndSetOnlyReassignsAnActiveOrderStillOwnedByOldRobot() {
        Order order = orderRepository.saveAndFlush(
                new Order("Customer", "Item", 2, 1, 5, 4));
        order.setAssignedRobotId(7L);
        order.setStatus(OrderStatus.IN_PROGRESS);
        order = orderRepository.saveAndFlush(order);

        assertEquals(1, orderRepository.reassignRobotIfStillOwned(
                order.getId(),
                7L,
                8L,
                LocalDateTime.now(),
                List.of(OrderStatus.ASSIGNED, OrderStatus.IN_PROGRESS)));
        assertEquals(0, orderRepository.reassignRobotIfStillOwned(
                order.getId(),
                7L,
                9L,
                LocalDateTime.now(),
                List.of(OrderStatus.ASSIGNED, OrderStatus.IN_PROGRESS)));
        assertEquals(8L, orderRepository.findById(order.getId()).orElseThrow().getAssignedRobotId());
    }

    @Test
    void onlyOneConcurrentWorkerClaimsTheSameDueJob() throws Exception {
        OrderReassignmentJob job = saveDueJob();
        LocalDateTime now = LocalDateTime.now().plusMinutes(1);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            List<Future<Integer>> claims = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                String token = UUID.randomUUID().toString();
                claims.add(executor.submit(() -> {
                    start.await();
                    return jobRepository.claimDueJob(
                            job.getId(),
                            OrderReassignmentJobStatus.PENDING,
                            OrderReassignmentJobStatus.PROCESSING,
                            now,
                            now.plusSeconds(60),
                            token);
                }));
            }
            start.countDown();

            assertEquals(1, claims.get(0).get() + claims.get(1).get());
            assertEquals(OrderReassignmentJobStatus.PROCESSING,
                    jobRepository.findById(job.getId()).orElseThrow().getStatus());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void reclaimsProcessingJobAfterLeaseExpires() {
        OrderReassignmentJob job = saveDueJob();
        LocalDateTime firstClaimTime = LocalDateTime.now().plusMinutes(1);
        String firstToken = UUID.randomUUID().toString();
        assertEquals(1, jobRepository.claimDueJob(
                job.getId(),
                OrderReassignmentJobStatus.PENDING,
                OrderReassignmentJobStatus.PROCESSING,
                firstClaimTime,
                firstClaimTime.plusSeconds(10),
                firstToken));

        String recoveryToken = UUID.randomUUID().toString();
        LocalDateTime recoveryTime = firstClaimTime.plusSeconds(11);
        assertEquals(1, jobRepository.claimDueJob(
                job.getId(),
                OrderReassignmentJobStatus.PENDING,
                OrderReassignmentJobStatus.PROCESSING,
                recoveryTime,
                recoveryTime.plusSeconds(60),
                recoveryToken));

        OrderReassignmentJob recovered = jobRepository.findById(job.getId()).orElseThrow();
        assertEquals(recoveryToken, recovered.getLeaseToken());
        assertEquals(2, recovered.getAttemptCount());
    }

    private OrderReassignmentJob saveDueJob() {
        return jobRepository.saveAndFlush(new OrderReassignmentJob(
                UUID.randomUUID().toString(),
                42L,
                7L,
                14,
                Instant.now()));
    }
}
