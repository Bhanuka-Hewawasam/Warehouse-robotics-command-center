package com.warehouse.order.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderDeliverySimulationService {

    private final OrderService orderService;

    public OrderDeliverySimulationService(OrderService orderService) {
        this.orderService = orderService;
    }

    @Scheduled(fixedRate = 2000)
    public void advanceDeliveries() {
        orderService.advanceActiveOrders();
    }
}
