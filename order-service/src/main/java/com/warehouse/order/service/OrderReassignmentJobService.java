package com.warehouse.order.service;

import com.warehouse.order.dto.BatteryLowEvent;
import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.repository.OrderReassignmentJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderReassignmentJobService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderReassignmentJobService.class);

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
}
