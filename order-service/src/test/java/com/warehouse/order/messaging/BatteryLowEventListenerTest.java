package com.warehouse.order.messaging;

import com.warehouse.order.dto.BatteryLowEvent;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderRepository;
import com.warehouse.order.service.OrderReassignmentJobService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(MockitoExtension.class)
class BatteryLowEventListenerTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderReassignmentJobService reassignmentJobService;

    @InjectMocks
    private BatteryLowEventListener listener;

    @Test
    void readsAndRecognizesAnActiveOrderAssignedToTheEventRobot() {
        Order order = createOrder(42L, 7L, OrderStatus.ASSIGNED);
        when(orderRepository.findByAssignedRobotId(7L)).thenReturn(List.of(order));
        BatteryLowEvent event = validEvent(7L, 42L);

        listener.handleBatteryLowEvent(event);

        verify(orderRepository).findByAssignedRobotId(7L);
        verify(reassignmentJobService).enqueue(event);
    }

    @Test
    void doesNotTreatCompletedOrderAsActive() {
        Order completedOrder = createOrder(42L, 7L, OrderStatus.COMPLETED);
        when(orderRepository.findByAssignedRobotId(7L)).thenReturn(List.of(completedOrder));

        listener.handleBatteryLowEvent(validEvent(7L, 42L));

        verify(orderRepository).findByAssignedRobotId(7L);
        verify(reassignmentJobService, never()).enqueue(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void doesNotQueryOrdersForAnInvalidEvent() {
        BatteryLowEvent event = validEvent(7L, 42L);
        event.setBatteryLevel(15);

        listener.handleBatteryLowEvent(event);

        verify(orderRepository, never()).findByAssignedRobotId(7L);
        verify(reassignmentJobService, never()).enqueue(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void propagatesJobPersistenceFailure() {
        Order order = createOrder(42L, 7L, OrderStatus.ASSIGNED);
        when(orderRepository.findByAssignedRobotId(7L)).thenReturn(List.of(order));
        BatteryLowEvent event = validEvent(7L, 42L);
        doThrow(new DataIntegrityViolationException("Could not persist job"))
                .when(reassignmentJobService).enqueue(event);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> listener.handleBatteryLowEvent(event));
    }

    private Order createOrder(Long orderId, Long robotId, OrderStatus status) {
        Order order = new Order("Customer", "Item", 2, 1, 5, 4);
        order.setId(orderId);
        order.setAssignedRobotId(robotId);
        order.setStatus(status);
        return order;
    }

    private BatteryLowEvent validEvent(Long robotId, Long orderId) {
        BatteryLowEvent event = new BatteryLowEvent();
        event.setEventId("4a5b6c7d-8e9f-4012-8a3b-4c5d6e7f8091");
        event.setRobotId(robotId);
        event.setOrderId(orderId);
        event.setBatteryLevel(14);
        event.setOccurredAt(Instant.parse("2026-12-05T00:00:00Z"));
        return event;
    }
}
