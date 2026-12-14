package com.warehouse.order.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.warehouse.order.dto.BatteryLowEvent;
import com.warehouse.order.dto.OrderReassignedEvent;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.DefaultClassMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;

import java.util.Map;

@Configuration
public class RabbitMqConfig {

    public static final String EXCHANGE_NAME = "warehouse.events";
    public static final String BATTERY_LOW_QUEUE_NAME = "order.battery-low";
    public static final String BATTERY_LOW_ROUTING_KEY = "robot.battery-low";
    public static final String ORDER_REASSIGNED_QUEUE_NAME = "order.order-reassigned";
    public static final String ORDER_REASSIGNED_ROUTING_KEY = "order.reassigned";

    @Bean
    public TopicExchange warehouseEventsExchange() {
        return new TopicExchange(EXCHANGE_NAME, true, false);
    }

    @Bean
    public Queue batteryLowQueue() {
        return new Queue(BATTERY_LOW_QUEUE_NAME, true);
    }

    @Bean
    public Queue orderReassignedQueue() {
        return new Queue(ORDER_REASSIGNED_QUEUE_NAME, true);
    }

    @Bean
    public Binding batteryLowBinding(
            @Qualifier("batteryLowQueue") Queue batteryLowQueue,
            TopicExchange warehouseEventsExchange) {
        return BindingBuilder.bind(batteryLowQueue)
                .to(warehouseEventsExchange)
                .with(BATTERY_LOW_ROUTING_KEY);
    }

    @Bean
    public Binding orderReassignedBinding(
            @Qualifier("orderReassignedQueue") Queue orderReassignedQueue,
            TopicExchange warehouseEventsExchange) {
        return BindingBuilder.bind(orderReassignedQueue)
                .to(warehouseEventsExchange)
                .with(ORDER_REASSIGNED_ROUTING_KEY);
    }

    @Bean
    public MessageConverter rabbitMessageConverter(ObjectMapper objectMapper) {
        DefaultClassMapper classMapper = new DefaultClassMapper();
        classMapper.setIdClassMapping(Map.<String, Class<?>>of(
                "battery-low-event", BatteryLowEvent.class,
                "com.warehouse.robot.dto.BatteryLowEvent", BatteryLowEvent.class,
                "order-reassigned-event", OrderReassignedEvent.class));

        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter(objectMapper);
        converter.setClassMapper(classMapper);
        return converter;
    }
}
