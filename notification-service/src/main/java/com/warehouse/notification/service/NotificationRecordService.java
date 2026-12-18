package com.warehouse.notification.service;

import com.warehouse.notification.dto.OrderReassignedEvent;
import com.warehouse.notification.entity.NotificationRecord;
import com.warehouse.notification.repository.NotificationRecordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class NotificationRecordService {

    private final NotificationRecordRepository repository;

    public NotificationRecordService(NotificationRecordRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public boolean recordIfAbsent(OrderReassignedEvent event) {
        if (repository.existsById(event.getEventId())) {
            return false;
        }

        repository.saveAndFlush(new NotificationRecord(event, Instant.now()));
        return true;
    }
}
