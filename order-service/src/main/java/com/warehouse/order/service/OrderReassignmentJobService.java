package com.warehouse.order.service;

import com.warehouse.order.dto.BatteryLowEvent;
import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStage;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import com.warehouse.order.repository.OrderReassignmentJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderReassignmentJobService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderReassignmentJobService.class);
    private static final int CLAIM_BATCH_SIZE = 20;
    private static final int LEASE_SECONDS = 60;
    private static final int MAX_BACKOFF_SECONDS = 300;

    private final OrderReassignmentJobRepository jobRepository;
    private final TransactionTemplate transactionTemplate;

    public OrderReassignmentJobService(
            OrderReassignmentJobRepository jobRepository,
            PlatformTransactionManager transactionManager) {
        this.jobRepository = jobRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public void enqueue(BatteryLowEvent event) {
        if (jobRepository.existsByEventId(event.getEventId())) {
            LOGGER.info("Reassignment job already exists for BatteryLowEvent {}", event.getEventId());
            return;
        }

        OrderReassignmentJob job = new OrderReassignmentJob(
                event.getEventId(),
                event.getOrderId(),
                event.getRobotId(),
                event.getBatteryLevel(),
                event.getOccurredAt());

        try {
            transactionTemplate.executeWithoutResult(status -> jobRepository.saveAndFlush(job));
        } catch (DataIntegrityViolationException ex) {
            if (jobRepository.existsByEventId(event.getEventId())) {
                LOGGER.info("Ignoring duplicate BatteryLowEvent {}", event.getEventId());
                return;
            }
            throw ex;
        }
    }

    public Optional<OrderReassignmentJob> claimNextDueJob() {
        return transactionTemplate.execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            List<Long> dueJobIds = jobRepository.findDueJobIds(
                    OrderReassignmentJobStatus.PENDING,
                    OrderReassignmentJobStatus.PROCESSING,
                    now,
                    PageRequest.of(0, CLAIM_BATCH_SIZE));

            for (Long jobId : dueJobIds) {
                String leaseToken = UUID.randomUUID().toString();
                int claimed = jobRepository.claimDueJob(
                        jobId,
                        OrderReassignmentJobStatus.PENDING,
                        OrderReassignmentJobStatus.PROCESSING,
                        now,
                        now.plusSeconds(LEASE_SECONDS),
                        leaseToken);
                if (claimed == 1) {
                    return jobRepository.findById(jobId);
                }
            }
            return Optional.empty();
        });
    }

    public boolean updateProgress(
            OrderReassignmentJob job,
            OrderReassignmentJobStage stage,
            Long candidateRobotId) {
        return jobRepository.updateProgress(
                job.getId(),
                OrderReassignmentJobStatus.PROCESSING,
                job.getLeaseToken(),
                stage,
                candidateRobotId,
                LocalDateTime.now()) == 1;
    }

    public boolean retry(
            OrderReassignmentJob job,
            String error,
            OrderReassignmentJobStage stage,
            Long candidateRobotId) {
        int attemptCount = Math.max(1, job.getAttemptCount());
        int backoffExponent = Math.min(attemptCount, 8);
        long backoffSeconds = Math.min(1L << backoffExponent, MAX_BACKOFF_SECONDS);
        LocalDateTime now = LocalDateTime.now();

        return jobRepository.scheduleRetry(
                job.getId(),
                OrderReassignmentJobStatus.PROCESSING,
                OrderReassignmentJobStatus.PENDING,
                job.getLeaseToken(),
                now.plusSeconds(backoffSeconds),
                truncate(error),
                stage,
                candidateRobotId,
                now) == 1;
    }

    public boolean complete(OrderReassignmentJob job) {
        return finish(job, OrderReassignmentJobStatus.COMPLETED);
    }

    public boolean markStale(OrderReassignmentJob job) {
        return finish(job, OrderReassignmentJobStatus.STALE);
    }

    private boolean finish(OrderReassignmentJob job, OrderReassignmentJobStatus status) {
        return jobRepository.finishJob(
                job.getId(),
                OrderReassignmentJobStatus.PROCESSING,
                status,
                job.getLeaseToken(),
                LocalDateTime.now()) == 1;
    }

    private String truncate(String error) {
        if (error == null || error.length() <= 2000) {
            return error;
        }
        return error.substring(0, 2000);
    }
}
