package com.warehouse.order.service;

import com.warehouse.order.dto.RobotCandidateResponse;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStage;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderReassignmentJobProcessorTest {

    private static final String ROBOTS_URL = "http://ROBOT-SERVICE/api/robots";
    private static final String ROBOT_URL = ROBOTS_URL + "/{robotId}";
    private static final String CLAIM_URL = ROBOT_URL + "/reassignment-claim";
    private static final String CLEAR_OLD_ORDER_URL =
            ROBOT_URL + "/clear-order-if-assigned?orderId={orderId}";

    @Mock
    private OrderReassignmentJobService jobService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private RestTemplate restTemplate;

    @Test
    void keepsJobPendingWhenNoIdleRobotHasEnoughBattery() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        OrderReassignmentJob job = createJob();
        RobotCandidateResponse oldRobot = robot(7L, 0, 0, 5, "CHARGING", 42L);
        RobotCandidateResponse lowBatteryCandidate = robot(8L, 0, 0, 23, "IDLE", null);
        when(jobService.claimNextDueJob()).thenReturn(Optional.of(job));
        when(orderRepository.findById(42L)).thenReturn(Optional.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 7L))
                .thenReturn(oldRobot);
        when(restTemplate.getForObject(ROBOTS_URL + "?status={status}",
                RobotCandidateResponse[].class, "IDLE"))
                .thenReturn(new RobotCandidateResponse[]{lowBatteryCandidate});
        when(jobService.retry(job,
                "No IDLE robot has enough battery for the remaining route",
                OrderReassignmentJobStage.READY,
                null)).thenReturn(true);

        processor().processNextDueJob();

        verify(restTemplate, never()).patchForObject(
                eq(CLAIM_URL), any(), eq(RobotCandidateResponse.class), eq(8L));
        verify(jobService).retry(
                job,
                "No IDLE robot has enough battery for the remaining route",
                OrderReassignmentJobStage.READY,
                null);
    }

    @Test
    void calculatesAssignedRouteBatteryAndClaimsRobotAsMoving() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        RobotCandidateResponse candidate = robot(8L, 0, 0, 80, "IDLE", null);
        RobotCandidateResponse claimed = robot(8L, 0, 0, 80, "MOVING", 42L);
        stubSuccessfulReassignment(order, candidate, claimed);

        processor().processNextDueJob();

        ArgumentCaptor<Map> requestCaptor = ArgumentCaptor.forClass(Map.class);
        verify(restTemplate).patchForObject(
                eq(CLAIM_URL), requestCaptor.capture(), eq(RobotCandidateResponse.class), eq(8L));
        assertEquals(24, requestCaptor.getValue().get("requiredBattery"));
        assertEquals("MOVING", requestCaptor.getValue().get("targetStatus"));
    }

    @Test
    void calculatesInProgressRouteBatteryAndClaimsRobotAsDelivering() {
        Order order = createOrder(OrderStatus.IN_PROGRESS);
        RobotCandidateResponse candidate = robot(8L, 1, 1, 80, "IDLE", null);
        RobotCandidateResponse claimed = robot(8L, 1, 1, 80, "DELIVERING", 42L);
        stubSuccessfulReassignment(order, candidate, claimed);

        processor().processNextDueJob();

        ArgumentCaptor<Map> requestCaptor = ArgumentCaptor.forClass(Map.class);
        verify(restTemplate).patchForObject(
                eq(CLAIM_URL), requestCaptor.capture(), eq(RobotCandidateResponse.class), eq(8L));
        assertEquals(22, requestCaptor.getValue().get("requiredBattery"));
        assertEquals("DELIVERING", requestCaptor.getValue().get("targetStatus"));
    }

    @Test
    void reconcilesTheSameCandidateAfterClaimTimeout() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        OrderReassignmentJob firstAttempt = createJob();
        RobotCandidateResponse candidate = robot(8L, 0, 0, 80, "IDLE", null);
        RobotCandidateResponse oldRobot = robot(7L, 0, 0, 5, "CHARGING", 42L);
        when(jobService.claimNextDueJob()).thenReturn(Optional.of(firstAttempt));
        when(orderRepository.findById(42L)).thenReturn(Optional.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 7L))
                .thenReturn(oldRobot);
        when(restTemplate.getForObject(ROBOTS_URL + "?status={status}",
                RobotCandidateResponse[].class, "IDLE"))
                .thenReturn(new RobotCandidateResponse[]{candidate});
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 8L))
                .thenReturn(candidate);
        when(restTemplate.patchForObject(
                eq(CLAIM_URL), any(), eq(RobotCandidateResponse.class), eq(8L)))
                .thenThrow(new ResourceAccessException("claim response timed out"));
        when(jobService.updateProgress(
                firstAttempt, OrderReassignmentJobStage.CLAIM_REQUESTED, 8L)).thenReturn(true);

        processor().processNextDueJob();

        verify(jobService).retry(
                firstAttempt,
                "claim response timed out",
                OrderReassignmentJobStage.CLAIM_REQUESTED,
                8L);
        verify(restTemplate, never()).patchForObject(
                eq(CLAIM_URL), any(), eq(RobotCandidateResponse.class), eq(9L));

        OrderReassignmentJob recovered = createJob();
        recovered.setStage(OrderReassignmentJobStage.CLAIM_REQUESTED);
        recovered.setCandidateRobotId(8L);
        RobotCandidateResponse nowClaimed = robot(8L, 0, 0, 80, "MOVING", 42L);
        when(jobService.claimNextDueJob()).thenReturn(Optional.of(recovered));
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 8L))
                .thenReturn(nowClaimed);
        when(orderRepository.reassignRobotIfStillOwned(
                eq(42L), eq(7L), eq(8L), any(), any())).thenReturn(1);
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 7L))
                .thenReturn(oldRobot);
        when(restTemplate.patchForObject(
                eq(CLEAR_OLD_ORDER_URL), isNull(), eq(RobotCandidateResponse.class), eq(7L), eq(42L)))
                .thenReturn(oldRobot);
        when(jobService.updateProgress(
                recovered, OrderReassignmentJobStage.CANDIDATE_CLAIMED, 8L)).thenReturn(true);
        when(jobService.updateProgress(
                recovered, OrderReassignmentJobStage.ORDER_UPDATED, 8L)).thenReturn(true);
        when(jobService.updateProgress(
                recovered, OrderReassignmentJobStage.OLD_ROBOT_CLEARED, 8L)).thenReturn(true);
        when(jobService.complete(recovered)).thenReturn(true);

        processor().processNextDueJob();

        verify(restTemplate).getForObject(ROBOTS_URL + "?status={status}",
                RobotCandidateResponse[].class, "IDLE");
        verify(restTemplate, times(1)).patchForObject(
                eq(CLAIM_URL), any(), eq(RobotCandidateResponse.class), eq(8L));
        verify(jobService).complete(recovered);
    }

    @Test
    void leavesClaimedCandidateForLeaseRecoveryWhenOrderUpdateFails() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        RobotCandidateResponse candidate = robot(8L, 0, 0, 80, "IDLE", null);
        RobotCandidateResponse claimed = robot(8L, 0, 0, 80, "MOVING", 42L);
        stubCandidateClaim(order, candidate, claimed);
        when(orderRepository.reassignRobotIfStillOwned(
                eq(42L), eq(7L), eq(8L), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("order database unavailable"));

        assertThrows(
                DataAccessResourceFailureException.class,
                () -> processor().processNextDueJob());

        verify(jobService).updateProgress(
                any(OrderReassignmentJob.class), eq(OrderReassignmentJobStage.CANDIDATE_CLAIMED), eq(8L));
        verify(restTemplate, never()).patchForObject(
                eq(CLEAR_OLD_ORDER_URL), isNull(), eq(RobotCandidateResponse.class), eq(7L), eq(42L));
        verify(jobService, never()).retry(
                any(OrderReassignmentJob.class), any(), any(), any());
    }

    @Test
    void retriesOldRobotCleanupWithoutRepeatingCandidateClaim() {
        Order order = createOrder(OrderStatus.ASSIGNED);
        RobotCandidateResponse candidate = robot(8L, 0, 0, 80, "IDLE", null);
        RobotCandidateResponse claimed = robot(8L, 0, 0, 80, "MOVING", 42L);
        RobotCandidateResponse oldRobot = robot(7L, 0, 0, 5, "CHARGING", 42L);
        stubCandidateClaim(order, candidate, claimed);
        when(orderRepository.reassignRobotIfStillOwned(
                eq(42L), eq(7L), eq(8L), any(), any())).thenReturn(1);
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 7L))
                .thenReturn(oldRobot, oldRobot);
        when(restTemplate.patchForObject(
                eq(CLEAR_OLD_ORDER_URL), isNull(), eq(RobotCandidateResponse.class), eq(7L), eq(42L)))
                .thenThrow(new ResourceAccessException("old robot cleanup timed out"));
        when(jobService.retry(
                any(OrderReassignmentJob.class),
                eq("old robot cleanup timed out"),
                eq(OrderReassignmentJobStage.ORDER_UPDATED),
                eq(8L))).thenReturn(true);

        processor().processNextDueJob();

        verify(jobService).retry(
                any(OrderReassignmentJob.class),
                eq("old robot cleanup timed out"),
                eq(OrderReassignmentJobStage.ORDER_UPDATED),
                eq(8L));
        verify(restTemplate).patchForObject(
                eq(CLAIM_URL), any(), eq(RobotCandidateResponse.class), eq(8L));
    }

    private void stubSuccessfulReassignment(
            Order order,
            RobotCandidateResponse candidate,
            RobotCandidateResponse claimed) {
        stubCandidateClaim(order, candidate, claimed);
        when(orderRepository.reassignRobotIfStillOwned(
                eq(42L), eq(7L), eq(8L), any(), any())).thenReturn(1);
        RobotCandidateResponse oldRobot = robot(7L, 0, 0, 5, "CHARGING", 42L);
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 7L))
                .thenReturn(oldRobot, oldRobot);
        when(restTemplate.patchForObject(
                eq(CLEAR_OLD_ORDER_URL), isNull(), eq(RobotCandidateResponse.class), eq(7L), eq(42L)))
                .thenReturn(oldRobot);
    }

    private void stubCandidateClaim(
            Order order,
            RobotCandidateResponse candidate,
            RobotCandidateResponse claimed) {
        OrderReassignmentJob job = createJob();
        when(jobService.claimNextDueJob()).thenReturn(Optional.of(job));
        when(orderRepository.findById(42L)).thenReturn(Optional.of(order));
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 7L))
                .thenReturn(robot(7L, 0, 0, 5, "CHARGING", 42L));
        when(restTemplate.getForObject(ROBOTS_URL + "?status={status}",
                RobotCandidateResponse[].class, "IDLE"))
                .thenReturn(new RobotCandidateResponse[]{candidate});
        when(restTemplate.getForObject(ROBOT_URL, RobotCandidateResponse.class, 8L))
                .thenReturn(candidate);
        when(restTemplate.patchForObject(
                eq(CLAIM_URL), any(), eq(RobotCandidateResponse.class), eq(8L)))
                .thenReturn(claimed);
        when(jobService.updateProgress(any(OrderReassignmentJob.class), any(), any())).thenReturn(true);
    }

    private OrderReassignmentJobProcessor processor() {
        return new OrderReassignmentJobProcessor(jobService, orderRepository, restTemplate);
    }

    private Order createOrder(OrderStatus status) {
        Order order = new Order("Customer", "Item", 2, 1, 5, 4);
        order.setId(42L);
        order.setAssignedRobotId(7L);
        order.setStatus(status);
        return order;
    }

    private OrderReassignmentJob createJob() {
        return new OrderReassignmentJob(
                "event-123", 42L, 7L, 14, Instant.parse("2026-12-05T00:00:00Z"));
    }

    private RobotCandidateResponse robot(
            Long id,
            int x,
            int y,
            int battery,
            String status,
            Long currentOrderId) {
        RobotCandidateResponse robot = new RobotCandidateResponse();
        robot.setId(id);
        robot.setXPos(x);
        robot.setYPos(y);
        robot.setBatteryLevel(battery);
        robot.setStatus(status);
        robot.setCurrentOrderId(currentOrderId);
        return robot;
    }
}
