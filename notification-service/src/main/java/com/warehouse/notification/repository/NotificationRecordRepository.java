package com.warehouse.notification.repository;

import com.warehouse.notification.entity.NotificationRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRecordRepository extends JpaRepository<NotificationRecord, String> {
}
