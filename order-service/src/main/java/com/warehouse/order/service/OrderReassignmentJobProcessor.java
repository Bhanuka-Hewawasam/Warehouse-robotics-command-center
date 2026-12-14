package com.warehouse.order.service;

import com.warehouse.order.dto.RobotCandidateResponse;
import com.warehouse.order.dto.RobotStateResponse;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderReassignmentJob;
import com.warehouse.order.entity.OrderReassignmentJobStage;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.LocalDateTime;

@Service
public class OrderReassignmentJobProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderReassignmentJobProcessor.class);
    private static final String ROBOTS_URL = "http://ROBOT-SERVICE/api/robots";
    private static final String ROBOT_URL = ROBOTS_URL + "/{robotId}";
    private static final String CLAIM_URL = ROBOT_URL + "/reassignment-claim";
    private static final String CLEAR_OLD_ORDER_URL =
            ROBOT_URL + "/clear-order-if-assigned?orderId={orderId}";
    private static final String RELEASE_CANDIDATE_URL =
            ROBOT_URL + "/release-reassignment-claim?orderId={orderId}&expectedStatus={expectedStatus}";
    private static final List<OrderStatus> ACTIVE_ORDER_STATUSES =
            List.of(OrderStatus.ASSIGNED, OrderStatus.IN_PROGRESS);

    private final OrderReassignmentJobService jobService;
    private final OrderReassignmentCompletionService completionService;
    private final OrderRepository orderRepository;
    private final RestTemplate restTemplate;

    public OrderReassignmentJobProcessor(
            OrderReassignmentJobService jobService,
            OrderReassignmentCompletionService completionService,
            OrderRepository orderRepository,
            RestTemplate restTemplate) {
        this.jobService = jobService;
        this.completionService = completionService;
        this.orderRepository = orderRepository;
        this.restTemplate = restTemplate;
    }

    @Scheduled(fixedDelay = 1000)
    public void processNextDueJob() {
        Optional<OrderReassignmentJob> claimedJob = jobService.claimNextDueJob();
        if (claimedJob.isEmpty()) {
            return;
        }

        OrderReassignmentJob job = claimedJob.get();
        try {
            processClaimedJob(job);
        } catch (RestClientException ex) {
            boolean rescheduled = jobService.retry(
                    job,
                    ex.getMessage(),
                    job.getStage(),
                    job.getCandidateRobotId());
            if (rescheduled) {
                LOGGER.warn("Reassignment job {} will retry from stage {}: {}",
                        job.getId(), job.getStage(), ex.getMessage());
            }
        }
    }

    private void processClaimedJob(OrderReassignmentJob job) {
        for (int step = 0; step < OrderReassignmentJobStage.values().length + 2; step++) {
            switch (job.getStage()) {
                case READY -> {
                    if (!prepareCandidate(job)) {
                        return;
                    }
                }
                case CLAIM_REQUESTED -> {
                    if (!claimOrReconcileCandidate(job)) {
                        return;
                    }
                }
                case CANDIDATE_CLAIMED -> {
                    if (!updateOrderOwner(job)) {
                        return;
                    }
                }
                case ORDER_UPDATED -> {
                    if (!clearOldRobotOrder(job)) {
                        return;
                    }
                }
                case OLD_ROBOT_CLEARED -> {
                    completionService.complete(job);
                    return;
                }
            }
        }
        throw new IllegalStateException("Reassignment job exceeded its expected stage transitions");
    }

    private boolean prepareCandidate(OrderReassignmentJob job) {
        Optional<Order> orderResult = orderRepository.findById(job.getOrderId());
        if (orderResult.isEmpty() || !isStillAssignedToOldRobot(orderResult.get(), job)) {
            jobService.markStale(job);
            return false;
        }

        RobotCandidateResponse oldRobot = getRobot(job.getOldRobotId());
        if (!RobotStateResponse.CHARGING.equals(oldRobot.getStatus())
                || !job.getOrderId().equals(oldRobot.getCurrentOrderId())) {
            jobService.markStale(job);
            return false;
        }

        RobotCandidateResponse[] idleRobots = restTemplate.getForObject(
                ROBOTS_URL + "?status={status}", RobotCandidateResponse[].class, "IDLE");
        if (idleRobots == null) {
            throw new RestClientException("robot-service returned an empty idle robot list");
        }

        RobotCandidateResponse candidate = Arrays.stream(idleRobots)
                .filter(this::isUnassignedIdleRobot)
                .filter(robot -> requiredBattery(orderResult.get(), robot).isPresent())
                .filter(robot -> robot.getBatteryLevel() >= requiredBattery(orderResult.get(), robot).get())
                .min((left, right) -> Long.compare(
                        requiredBattery(orderResult.get(), left).orElseThrow(),
                        requiredBattery(orderResult.get(), right).orElseThrow()))
                .orElse(null);

        if (candidate == null) {
            jobService.retry(
                    job,
                    "No IDLE robot has enough battery for the remaining route",
                    OrderReassignmentJobStage.READY,
                    null);
            return false;
        }

        if (!jobService.updateProgress(
                job, OrderReassignmentJobStage.CLAIM_REQUESTED, candidate.getId())) {
            return false;
        }
        job.setStage(OrderReassignmentJobStage.CLAIM_REQUESTED);
        job.setCandidateRobotId(candidate.getId());
        return true;
    }

    private boolean claimOrReconcileCandidate(OrderReassignmentJob job) {
        Optional<Order> orderResult = orderRepository.findById(job.getOrderId());
        RobotCandidateResponse candidate = getRobot(job.getCandidateRobotId());
        String candidateStatus = candidate.getStatus();
        boolean candidateAlreadyClaimed = job.getOrderId().equals(candidate.getCurrentOrderId())
                && ("MOVING".equals(candidateStatus) || "DELIVERING".equals(candidateStatus));
        boolean orderStillOwned = orderResult.isPresent()
                && isStillAssignedToOldRobot(orderResult.get(), job);
        if (candidateAlreadyClaimed
                && orderStillOwned
                && targetStatus(orderResult.get()).equals(candidateStatus)) {
            return updateStage(job, OrderReassignmentJobStage.CANDIDATE_CLAIMED, job.getCandidateRobotId());
        }

        if (!orderStillOwned) {
            if (candidateAlreadyClaimed) {
                releaseCandidate(job);
            }
            jobService.markStale(job);
            return false;
        }

        if (!candidateAlreadyClaimed && !isUnassignedIdleRobot(candidate)) {
            return resetCandidateAndContinue(job);
        }

        Optional<Long> requiredBattery = requiredBattery(orderResult.get(), candidate);
        if (requiredBattery.isEmpty() || candidate.getBatteryLevel() < requiredBattery.get()) {
            return resetCandidateAndContinue(job);
        }

        String targetStatus = targetStatus(orderResult.get());
        Map<String, Object> request = Map.of(
                "orderId", job.getOrderId(),
                "requiredBattery", Math.toIntExact(requiredBattery.get()),
                "expectedX", candidate.getXPos(),
                "expectedY", candidate.getYPos(),
                "targetStatus", targetStatus);

        try {
            RobotCandidateResponse claimed = restTemplate.patchForObject(
                    CLAIM_URL, request, RobotCandidateResponse.class, job.getCandidateRobotId());
            if (claimed == null) {
                throw new RestClientException("robot-service returned an empty claim response");
            }
            return updateStage(job, OrderReassignmentJobStage.CANDIDATE_CLAIMED, job.getCandidateRobotId());
        } catch (HttpClientErrorException.Conflict ex) {
            RobotCandidateResponse currentCandidate = getRobot(job.getCandidateRobotId());
            if (job.getOrderId().equals(currentCandidate.getCurrentOrderId())) {
                if (targetStatus.equals(currentCandidate.getStatus())) {
                    return updateStage(
                            job, OrderReassignmentJobStage.CANDIDATE_CLAIMED, job.getCandidateRobotId());
                }
                throw new RestClientException(
                        "Candidate claim conflicted while the candidate still holds this order", ex);
            }
            return resetCandidateAndContinue(job);
        }
    }

    private boolean updateOrderOwner(OrderReassignmentJob job) {
        Optional<Order> orderResult = orderRepository.findById(job.getOrderId());
        if (orderResult.isEmpty()) {
            releaseCandidate(job);
            jobService.markStale(job);
            return false;
        }

        Order order = orderResult.get();
        if (job.getCandidateRobotId().equals(order.getAssignedRobotId())
                && ACTIVE_ORDER_STATUSES.contains(order.getStatus())) {
            return updateStage(job, OrderReassignmentJobStage.ORDER_UPDATED, job.getCandidateRobotId());
        }

        if (!isStillAssignedToOldRobot(order, job)) {
            releaseCandidate(job);
            jobService.markStale(job);
            return false;
        }

        int updated = orderRepository.reassignRobotIfStillOwned(
                job.getOrderId(),
                job.getOldRobotId(),
                job.getCandidateRobotId(),
                LocalDateTime.now(),
                ACTIVE_ORDER_STATUSES);
        if (updated == 1) {
            return updateStage(job, OrderReassignmentJobStage.ORDER_UPDATED, job.getCandidateRobotId());
        }

        Optional<Order> refreshedOrder = orderRepository.findById(job.getOrderId());
        if (refreshedOrder.isPresent()
                && ACTIVE_ORDER_STATUSES.contains(refreshedOrder.get().getStatus())
                && job.getCandidateRobotId().equals(refreshedOrder.get().getAssignedRobotId())) {
            return updateStage(job, OrderReassignmentJobStage.ORDER_UPDATED, job.getCandidateRobotId());
        }
        if (refreshedOrder.isEmpty() || !isStillAssignedToOldRobot(refreshedOrder.get(), job)) {
            releaseCandidate(job);
            jobService.markStale(job);
            return false;
        }
        jobService.retry(
                job,
                "Order ownership compare-and-set did not update the expected row",
                OrderReassignmentJobStage.CANDIDATE_CLAIMED,
                job.getCandidateRobotId());
        return false;
    }

    private boolean clearOldRobotOrder(OrderReassignmentJob job) {
        RobotCandidateResponse oldRobot = getRobot(job.getOldRobotId());
        if (job.getOrderId().equals(oldRobot.getCurrentOrderId())) {
            restTemplate.patchForObject(
                    CLEAR_OLD_ORDER_URL,
                    null,
                    RobotCandidateResponse.class,
                    job.getOldRobotId(),
                    job.getOrderId());
        }
        completionService.complete(job);
        return false;
    }

    private boolean resetCandidateAndContinue(OrderReassignmentJob job) {
        if (!jobService.updateProgress(job, OrderReassignmentJobStage.READY, null)) {
            return false;
        }
        job.setStage(OrderReassignmentJobStage.READY);
        job.setCandidateRobotId(null);
        return true;
    }

    private boolean updateStage(
            OrderReassignmentJob job,
            OrderReassignmentJobStage stage,
            Long candidateRobotId) {
        if (!jobService.updateProgress(job, stage, candidateRobotId)) {
            return false;
        }
        job.setStage(stage);
        job.setCandidateRobotId(candidateRobotId);
        return true;
    }

    private RobotCandidateResponse getRobot(Long robotId) {
        RobotCandidateResponse robot = restTemplate.getForObject(
                ROBOT_URL, RobotCandidateResponse.class, robotId);
        if (robot == null) {
            throw new RestClientException("robot-service returned an empty robot response");
        }
        return robot;
    }

    private boolean isUnassignedIdleRobot(RobotCandidateResponse robot) {
        return robot.getId() != null
                && robot.getXPos() != null
                && robot.getYPos() != null
                && robot.getBatteryLevel() != null
                && "IDLE".equals(robot.getStatus())
                && robot.getCurrentOrderId() == null;
    }

    private boolean isStillAssignedToOldRobot(Order order, OrderReassignmentJob job) {
        return ACTIVE_ORDER_STATUSES.contains(order.getStatus())
                && job.getOldRobotId().equals(order.getAssignedRobotId());
    }

    private String targetStatus(Order order) {
        return order.getStatus() == OrderStatus.IN_PROGRESS
                ? "DELIVERING"
                : "MOVING";
    }

    private Optional<Long> requiredBattery(Order order, RobotCandidateResponse robot) {
        if (order == null || robot.getXPos() == null || robot.getYPos() == null) {
            return Optional.empty();
        }

        long remainingSteps;
        if (order.getStatus() == OrderStatus.ASSIGNED) {
            remainingSteps = manhattan(robot.getXPos(), robot.getYPos(), order.getPickupX(), order.getPickupY())
                    + manhattan(order.getPickupX(), order.getPickupY(), order.getDropX(), order.getDropY());
        } else if (order.getStatus() == OrderStatus.IN_PROGRESS) {
            remainingSteps = manhattan(robot.getXPos(), robot.getYPos(), order.getDropX(), order.getDropY());
        } else {
            return Optional.empty();
        }
        long required = remainingSteps + 15;
        return required <= Integer.MAX_VALUE ? Optional.of(required) : Optional.empty();
    }

    private long manhattan(int x1, int y1, int x2, int y2) {
        return Math.abs((long) x1 - x2) + Math.abs((long) y1 - y2);
    }

    private void releaseCandidate(OrderReassignmentJob job) {
        RobotCandidateResponse candidate = getRobot(job.getCandidateRobotId());
        if (!job.getOrderId().equals(candidate.getCurrentOrderId())) {
            return;
        }
        String expectedStatus = candidate.getStatus();
        if (!"MOVING".equals(expectedStatus) && !"DELIVERING".equals(expectedStatus)) {
            throw new RestClientException(
                    "Candidate robot status changed before its reassignment claim could be released");
        }
        try {
            restTemplate.patchForObject(
                    RELEASE_CANDIDATE_URL,
                    null,
                    RobotCandidateResponse.class,
                    job.getCandidateRobotId(),
                    job.getOrderId(),
                    expectedStatus);
        } catch (HttpClientErrorException.Conflict ex) {
            candidate = getRobot(job.getCandidateRobotId());
            if (job.getOrderId().equals(candidate.getCurrentOrderId())) {
                throw ex;
            }
        }
    }
}
