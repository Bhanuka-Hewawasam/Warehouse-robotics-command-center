package com.warehouse.order.service;

import com.warehouse.order.dto.BatteryLowEvent;
import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import com.warehouse.order.repository.OrderReassignmentJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

class OrderReassignmentJobServiceTest {

    private OrderReassignmentJobRepository jobRepository;
    private PlatformTransactionManager transactionManager;
    private OrderReassignmentJobService jobService;

    @BeforeEach
    void setUp() {
        jobRepository = mock(OrderReassignmentJobRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        jobService = new OrderReassignmentJobService(jobRepository, transactionManager);
    }

    @Test
    void persistsPendingJobWithBatteryLowEventDetails() {
        BatteryLowEvent event = validEvent();
        when(jobRepository.existsByEventId(event.getEventId())).thenReturn(false);
        when(jobRepository.saveAndFlush(any(OrderReassignmentJob.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        jobService.enqueue(event);

        org.mockito.ArgumentCaptor<OrderReassignmentJob> jobCaptor =
                org.mockito.ArgumentCaptor.forClass(OrderReassignmentJob.class);
        verify(jobRepository).saveAndFlush(jobCaptor.capture());
        OrderReassignmentJob job = jobCaptor.getValue();
        assertEquals(event.getEventId(), job.getEventId());
        assertEquals(event.getOrderId(), job.getOrderId());
        assertEquals(event.getRobotId(), job.getOldRobotId());
        assertEquals(event.getBatteryLevel(), job.getBatteryLevel());
        assertEquals(event.getOccurredAt(), job.getEventOccurredAt());
        assertEquals(OrderReassignmentJobStatus.PENDING, job.getStatus());
        assertEquals(0, job.getAttemptCount());
        assertNotNull(job.getNextAttemptAt());
        assertNull(job.getLastError());
        assertNotNull(job.getCreatedAt());
        assertNotNull(job.getUpdatedAt());
    }

    @Test
    void doesNotPersistAnEventIdAlreadyRecorded() {
        BatteryLowEvent event = validEvent();
        when(jobRepository.existsByEventId(event.getEventId())).thenReturn(true);

        jobService.enqueue(event);

        verify(jobRepository, never()).saveAndFlush(any(OrderReassignmentJob.class));
    }

    @Test
    void treatsConcurrentUniqueEventIdViolationAsDuplicateOnlyWhenRowExists() {
        BatteryLowEvent event = validEvent();
        when(jobRepository.existsByEventId(event.getEventId())).thenReturn(false, true);
        when(jobRepository.saveAndFlush(any(OrderReassignmentJob.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate event ID"));

        jobService.enqueue(event);

        verify(jobRepository, times(2)).existsByEventId(event.getEventId());
    }

    @Test
    void propagatesUnrelatedPersistenceFailure() {
        BatteryLowEvent event = validEvent();
        DataIntegrityViolationException failure =
                new DataIntegrityViolationException("Unrelated constraint failure");
        when(jobRepository.existsByEventId(event.getEventId())).thenReturn(false, false);
        when(jobRepository.saveAndFlush(any(OrderReassignmentJob.class))).thenThrow(failure);

        DataIntegrityViolationException thrown = assertThrows(
                DataIntegrityViolationException.class,
                () -> jobService.enqueue(event));

        assertEquals(failure, thrown);
    }

    private BatteryLowEvent validEvent() {
        BatteryLowEvent event = new BatteryLowEvent();
        event.setEventId("4a5b6c7d-8e9f-4012-8a3b-4c5d6e7f8091");
        event.setRobotId(7L);
        event.setOrderId(42L);
        event.setBatteryLevel(14);
        event.setOccurredAt(Instant.parse("2026-12-05T00:00:00Z"));
        return event;
    }
}
