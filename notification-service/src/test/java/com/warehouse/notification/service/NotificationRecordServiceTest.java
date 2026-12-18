package com.warehouse.notification.service;

import com.warehouse.notification.dto.OrderReassignedEvent;
import com.warehouse.notification.entity.NotificationRecord;
import com.warehouse.notification.repository.NotificationRecordRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:notificationdb;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.flyway.enabled=true"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(NotificationRecordService.class)
class NotificationRecordServiceTest {

    @Autowired
    private NotificationRecordService service;

    @Autowired
    private NotificationRecordRepository repository;

    @Test
    void persistsOneInboxRecordAndTreatsDuplicateEventIdAsSuccess() {
        OrderReassignedEvent event = event();

        assertTrue(service.recordIfAbsent(event));
        assertFalse(service.recordIfAbsent(event));

        assertEquals(1, repository.count());
        NotificationRecord record = repository.findById(event.getEventId()).orElseThrow();
        assertEquals(42L, record.getOrderId());
        assertEquals(7L, record.getOldRobotId());
        assertEquals(8L, record.getNewRobotId());
        assertEquals("IN_PROGRESS", record.getOrderStatus());
        assertEquals(event.getOccurredAt(), record.getEventOccurredAt());
        assertNotNull(record.getReceivedAt());
    }

    private OrderReassignedEvent event() {
        OrderReassignedEvent event = new OrderReassignedEvent();
        event.setEventId("c1aa82df-712a-4c8f-b10b-9600a5b932a1");
        event.setOrderId(42L);
        event.setOldRobotId(7L);
        event.setNewRobotId(8L);
        event.setOrderStatus("IN_PROGRESS");
        event.setOccurredAt(Instant.parse("2026-12-05T00:00:00Z"));
        return event;
    }
}
