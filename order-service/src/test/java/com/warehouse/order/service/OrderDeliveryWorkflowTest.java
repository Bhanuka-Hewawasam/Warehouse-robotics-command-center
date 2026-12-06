package com.warehouse.order.service;

import com.warehouse.order.dto.RobotMovementRequest;
import com.warehouse.order.dto.RobotStateResponse;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderRepository;
import com.warehouse.order.repository.OrderReassignmentJobRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("null")
class OrderDeliveryWorkflowTest {

    private static final String ROBOT_URL = "http://ROBOT-SERVICE/api/robots/{robotId}";
    private static final String MOVE_STEP_URL = ROBOT_URL + "/move-step";
    private static final String ROBOT_STATUS_URL = ROBOT_URL + "/status?status={status}";
    private static final String CLEAR_ORDER_URL = ROBOT_URL + "/clear-order";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderReassignmentJobRepository reassignmentJobRepository;

    @Mock
    private RestTemplate restTemplate;

    @InjectMocks
    private OrderService orderService;

    @Test
    void movesAssignedOrderTowardPickupAndStartsDeliveryOnArrival() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        RobotStateResponse beforeMove = robotState(0, 0, "MOVING", 42L);
        RobotStateResponse atPickup = robotState(2, 1, "MOVING", 42L);
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotStateResponse.class, 7L)).thenReturn(beforeMove);
        when(restTemplate.patchForObject(eq(MOVE_STEP_URL), any(RobotMovementRequest.class),
                eq(RobotStateResponse.class), eq(7L))).thenReturn(atPickup);
        when(orderRepository.save(order)).thenReturn(order);

        orderService.advanceActiveOrders();

        assertEquals(OrderStatus.IN_PROGRESS, order.getStatus());
        ArgumentCaptor<RobotMovementRequest> requestCaptor =
                ArgumentCaptor.forClass(RobotMovementRequest.class);
        verify(restTemplate).patchForObject(eq(MOVE_STEP_URL), requestCaptor.capture(),
                eq(RobotStateResponse.class), eq(7L));
        assertEquals(2, requestCaptor.getValue().getTargetX());
        assertEquals(1, requestCaptor.getValue().getTargetY());
        verify(restTemplate).patchForObject(eq(ROBOT_STATUS_URL), isNull(),
                eq(Void.class), eq(7L), eq("DELIVERING"));
    }

    @Test
    void completesOrderAndReleasesRobotWhenAlreadyAtDropLocation() {
        Order order = createOrder(OrderStatus.IN_PROGRESS);
        RobotStateResponse atDrop = robotState(5, 4, "DELIVERING", 42L);
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotStateResponse.class, 7L)).thenReturn(atDrop);
        when(orderRepository.save(order)).thenReturn(order);

        orderService.advanceActiveOrders();

        assertEquals(OrderStatus.COMPLETED, order.getStatus());
        verify(restTemplate).patchForObject(eq(CLEAR_ORDER_URL), isNull(), eq(Void.class), eq(7L));
        verify(restTemplate).patchForObject(eq(ROBOT_STATUS_URL), isNull(),
                eq(Void.class), eq(7L), eq("IDLE"));
    }

    @Test
    void retriesDropCompletionWhenRobotOrderWasAlreadyCleared() {
        Order order = createOrder(OrderStatus.IN_PROGRESS);
        RobotStateResponse atDrop = robotState(5, 4, "DELIVERING", null);
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotStateResponse.class, 7L)).thenReturn(atDrop);
        when(orderRepository.save(order)).thenReturn(order);

        orderService.advanceActiveOrders();

        assertEquals(OrderStatus.COMPLETED, order.getStatus());
        verify(restTemplate).patchForObject(eq(ROBOT_STATUS_URL), isNull(),
                eq(Void.class), eq(7L), eq("IDLE"));
    }

    @Test
    void preservesChargingStatusWhenOrderReachesPickup() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        RobotStateResponse atPickup = robotState(2, 1, "CHARGING", 42L);
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotStateResponse.class, 7L)).thenReturn(atPickup);
        when(orderRepository.save(order)).thenReturn(order);

        orderService.advanceActiveOrders();

        assertEquals(OrderStatus.IN_PROGRESS, order.getStatus());
        verify(restTemplate, never()).patchForObject(eq(ROBOT_STATUS_URL), isNull(),
                eq(Void.class), eq(7L), eq("DELIVERING"));
    }

    @Test
    void skipsOrderWhileReassignmentJobIsActive() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(order));
        when(reassignmentJobRepository.existsByOrderIdAndStatusIn(
                eq(42L), anyCollection())).thenReturn(true);

        orderService.advanceActiveOrders();

        verify(restTemplate, never()).getForObject(
                eq(ROBOT_URL), eq(RobotStateResponse.class), eq(7L));
        verify(orderRepository, never()).save(order);
    }

    @Test
    void usesDropCoordinatesForAnInProgressOrder() {
        Order order = createOrder(OrderStatus.IN_PROGRESS);
        RobotStateResponse beforeMove = robotState(2, 1, "DELIVERING", 42L);
        RobotStateResponse afterMove = robotState(3, 1, "DELIVERING", 42L);
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotStateResponse.class, 7L)).thenReturn(beforeMove);
        when(restTemplate.patchForObject(eq(MOVE_STEP_URL), any(RobotMovementRequest.class),
                eq(RobotStateResponse.class), eq(7L))).thenReturn(afterMove);

        orderService.advanceActiveOrders();

        ArgumentCaptor<RobotMovementRequest> requestCaptor =
                ArgumentCaptor.forClass(RobotMovementRequest.class);
        verify(restTemplate).patchForObject(eq(MOVE_STEP_URL), requestCaptor.capture(),
                eq(RobotStateResponse.class), eq(7L));
        assertEquals(5, requestCaptor.getValue().getTargetX());
        assertEquals(4, requestCaptor.getValue().getTargetY());
        assertEquals(OrderStatus.IN_PROGRESS, order.getStatus());
    }

    @Test
    void completesOrderWithoutOverridingChargingStatusAtDrop() {
        Order order = createOrder(OrderStatus.IN_PROGRESS);
        RobotStateResponse atDrop = robotState(5, 4, "CHARGING", 42L);
        when(orderRepository.findByStatusIn(any())).thenReturn(List.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotStateResponse.class, 7L)).thenReturn(atDrop);
        when(orderRepository.save(order)).thenReturn(order);

        orderService.advanceActiveOrders();

        assertEquals(OrderStatus.COMPLETED, order.getStatus());
        verify(restTemplate).patchForObject(eq(CLEAR_ORDER_URL), isNull(), eq(Void.class), eq(7L));
        verify(restTemplate, never()).patchForObject(eq(ROBOT_STATUS_URL), isNull(),
                eq(Void.class), eq(7L), eq("IDLE"));
    }

    private Order createOrder(OrderStatus status) {
        Order order = new Order("Customer", "Item", 2, 1, 5, 4);
        order.setId(42L);
        order.setAssignedRobotId(7L);
        order.setStatus(status);
        return order;
    }

    private RobotStateResponse robotState(int xPos, int yPos, String status, Long orderId) {
        RobotStateResponse robot = new RobotStateResponse();
        robot.setXPos(xPos);
        robot.setYPos(yPos);
        robot.setStatus(status);
        robot.setCurrentOrderId(orderId);
        return robot;
    }
}
