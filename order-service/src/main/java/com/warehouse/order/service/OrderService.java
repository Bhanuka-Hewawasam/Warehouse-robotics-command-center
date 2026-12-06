package com.warehouse.order.service;

import com.warehouse.order.dto.OrderRequest;
import com.warehouse.order.dto.OrderResponse;
import com.warehouse.order.dto.RobotMovementRequest;
import com.warehouse.order.dto.RobotStateResponse;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderReassignmentJobStatus;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderRepository;
import com.warehouse.order.repository.OrderReassignmentJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.stream.Collectors;

/**
 * All business logic for orders lives here. The Controller only handles
 * HTTP concerns (status codes, request/response mapping) and delegates
 * the actual work to this class.
 */
@Service
public class OrderService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrderService.class);
    private static final String ROBOT_URL = "http://ROBOT-SERVICE/api/robots/{robotId}";
    private static final String MOVE_STEP_URL = ROBOT_URL + "/move-step";
    private static final String ROBOT_STATUS_URL = ROBOT_URL + "/status?status={status}";
    private static final String CLEAR_ORDER_URL = ROBOT_URL + "/clear-order";
    private static final List<OrderReassignmentJobStatus> ACTIVE_REASSIGNMENT_JOB_STATUSES =
            List.of(OrderReassignmentJobStatus.PENDING, OrderReassignmentJobStatus.PROCESSING);

    private final OrderRepository orderRepository;
    private final OrderReassignmentJobRepository reassignmentJobRepository;
    private final RestTemplate restTemplate;

    @Autowired
    public OrderService(
            OrderRepository orderRepository,
            OrderReassignmentJobRepository reassignmentJobRepository,
            RestTemplate restTemplate) {
        this.orderRepository = orderRepository;
        this.reassignmentJobRepository = reassignmentJobRepository;
        this.restTemplate = restTemplate;
    }

    // Create a new order, starting as PENDING with no robot assigned
    public OrderResponse createOrder(OrderRequest request) {
        Order order = new Order(
                request.getCustomerName(),
                request.getItemDescription(),
                request.getPickupX(),
                request.getPickupY(),
                request.getDropX(),
                request.getDropY()
        );

        Order saved = orderRepository.save(order);
        return OrderResponse.fromEntity(saved);
    }

    // Get every order in the system
    public List<OrderResponse> getAllOrders() {
        return orderRepository.findAll()
                .stream()
                .map(OrderResponse::fromEntity)
                .collect(Collectors.toList());
    }

    // Get a single order by ID, or throw if it doesn't exist
    public OrderResponse getOrderById(Long id) {
        Order order = findOrderOrThrow(id);
        return OrderResponse.fromEntity(order);
    }

    // Get every order currently in a given status (e.g. all PENDING orders)
    public List<OrderResponse> getOrdersByStatus(OrderStatus status) {
        return orderRepository.findByStatus(status)
                .stream()
                .map(OrderResponse::fromEntity)
                .collect(Collectors.toList());
    }

    // Assign a robot to this order. Calls robot-service's own assign-order
    // endpoint (PATCH /api/robots/{robotId}/assign-order) via Eureka discovery
    // so both services agree on who is doing what - order-service doesn't
    // touch the robots table directly.
    public OrderResponse assignRobot(Long orderId, Long robotId) {
        Order order = findOrderOrThrow(orderId);

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new IllegalArgumentException(
                    "Order " + orderId + " is already " + order.getStatus() + " - cannot assign a robot");
        }

        String url = "http://ROBOT-SERVICE/api/robots/{robotId}/assign-order?orderId={orderId}";

        try {
            restTemplate.patchForObject(url, null, Void.class, robotId, orderId);
        } catch (RestClientException ex) {
            throw new IllegalStateException(
                    "Could not reach robot-service to assign robot " + robotId + ": " + ex.getMessage());
        }

        order.setAssignedRobotId(robotId);
        order.setStatus(OrderStatus.ASSIGNED);
        Order saved = orderRepository.save(order);
        return OrderResponse.fromEntity(saved);
    }

    // Move an order along its lifecycle (e.g. ASSIGNED -> IN_PROGRESS -> COMPLETED)
    public OrderResponse updateStatus(Long id, OrderStatus newStatus) {
        Order order = findOrderOrThrow(id);
        order.setStatus(newStatus);
        Order saved = orderRepository.save(order);
        return OrderResponse.fromEntity(saved);
    }

    // Process orders owned by this service; robot state is accessed only through robot-service APIs.
    public void advanceActiveOrders() {
        List<Order> activeOrders = orderRepository.findByStatusIn(
                List.of(OrderStatus.ASSIGNED, OrderStatus.IN_PROGRESS));

        for (Order order : activeOrders) {
            if (reassignmentJobRepository.existsByOrderIdAndStatusIn(
                    order.getId(), ACTIVE_REASSIGNMENT_JOB_STATUSES)) {
                LOGGER.info("Skipping order {} while reassignment is active", order.getId());
                continue;
            }

            try {
                advanceOrder(order);
            } catch (RestClientException ex) {
                LOGGER.error("Could not advance order {} through robot-service: {}",
                        order.getId(), ex.getMessage());
            }
        }
    }

    private void advanceOrder(Order order) {
        Long robotId = order.getAssignedRobotId();
        if (robotId == null) {
            LOGGER.warn("Skipping active order {} because it has no assigned robot", order.getId());
            return;
        }

        Integer targetX = order.getStatus() == OrderStatus.ASSIGNED
                ? order.getPickupX()
                : order.getDropX();
        Integer targetY = order.getStatus() == OrderStatus.ASSIGNED
                ? order.getPickupY()
                : order.getDropY();

        RobotStateResponse robot = restTemplate.getForObject(ROBOT_URL, RobotStateResponse.class, robotId);
        if (robot == null) {
            throw new RestClientException("robot-service returned an empty robot response");
        }

        boolean atTarget = robot.getXPos().equals(targetX)
                && robot.getYPos().equals(targetY);
        boolean completingDropAfterPartialFailure = order.getStatus() == OrderStatus.IN_PROGRESS
                && atTarget
                && robot.getCurrentOrderId() == null;

        if (!completingDropAfterPartialFailure
                && !order.getId().equals(robot.getCurrentOrderId())) {
            LOGGER.warn("Skipping order {} because robot {} is not assigned to it",
                    order.getId(), robotId);
            return;
        }

        if (atTarget) {
            handleArrival(order, robot, robotId);
            return;
        }

        if (RobotStateResponse.CHARGING.equals(robot.getStatus())) {
            LOGGER.info("Order {} is waiting because robot {} is CHARGING", order.getId(), robotId);
            return;
        }

        if (!RobotStateResponse.MOVING.equals(robot.getStatus())
                && !RobotStateResponse.DELIVERING.equals(robot.getStatus())) {
            LOGGER.warn("Skipping order {} because robot {} has status {}",
                    order.getId(), robotId, robot.getStatus());
            return;
        }

        RobotMovementRequest movementRequest = new RobotMovementRequest(targetX, targetY);
        RobotStateResponse movedRobot = restTemplate.patchForObject(
                MOVE_STEP_URL, movementRequest, RobotStateResponse.class, robotId);
        if (movedRobot == null) {
            throw new RestClientException("robot-service returned an empty movement response");
        }

        if (movedRobot.getXPos().equals(targetX)
                && movedRobot.getYPos().equals(targetY)) {
            handleArrival(order, movedRobot, robotId);
        }
    }

    private void handleArrival(Order order, RobotStateResponse robot, Long robotId) {
        if (order.getStatus() == OrderStatus.ASSIGNED) {
            if (!RobotStateResponse.CHARGING.equals(robot.getStatus())) {
                restTemplate.patchForObject(
                        ROBOT_STATUS_URL, null, Void.class, robotId, RobotStateResponse.DELIVERING);
            }
            order.setStatus(OrderStatus.IN_PROGRESS);
            orderRepository.save(order);
            LOGGER.info("Robot {} reached pickup for order {}; order is now IN_PROGRESS",
                    robotId, order.getId());
            return;
        }

        if (order.getStatus() == OrderStatus.IN_PROGRESS) {
            if (order.getId().equals(robot.getCurrentOrderId())) {
                restTemplate.patchForObject(CLEAR_ORDER_URL, null, Void.class, robotId);
            }
            if (!RobotStateResponse.IDLE.equals(robot.getStatus())
                    && !RobotStateResponse.CHARGING.equals(robot.getStatus())) {
                restTemplate.patchForObject(
                        ROBOT_STATUS_URL, null, Void.class, robotId, RobotStateResponse.IDLE);
            }
            order.setStatus(OrderStatus.COMPLETED);
            orderRepository.save(order);
            LOGGER.info("Robot {} reached drop location for order {}; order is COMPLETED",
                    robotId, order.getId());
        }
    }

    public void deleteOrder(Long id) {
        if (!orderRepository.existsById(id)) {
            throw new OrderNotFoundException(id);
        }
        orderRepository.deleteById(id);
    }

    // Shared lookup used by every method above
    private Order findOrderOrThrow(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }
}