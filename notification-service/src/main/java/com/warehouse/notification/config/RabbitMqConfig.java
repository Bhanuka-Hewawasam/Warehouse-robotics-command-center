package com.warehouse.notification.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.warehouse.notification.dto.OrderReassignedEvent;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.DefaultClassMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class RabbitMqConfig {

    public static final String EXCHANGE_NAME = "warehouse.events";
    public static final String ORDER_REASSIGNED_QUEUE_NAME = "order.order-reassigned";
    public static final String ORDER_REASSIGNED_ROUTING_KEY = "order.reassigned";
    public static final String PARKING_QUEUE_NAME = "notification.order-reassigned.failed";
    public static final String ORDER_REASSIGNED_TYPE_ID = "order-reassigned-event";

    @Bean
    public TopicExchange warehouseEventsExchange() {
        return new TopicExchange(EXCHANGE_NAME, true, false);
    }

    @Bean
    public Queue orderReassignedQueue() {
        return new Queue(ORDER_REASSIGNED_QUEUE_NAME, true);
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
    public Queue notificationParkingQueue() {
        return new Queue(PARKING_QUEUE_NAME, true);
    }

    @Bean
    public MessageConverter notificationMessageConverter(ObjectMapper objectMapper) {
        DefaultClassMapper classMapper = new DefaultClassMapper();
        classMapper.setIdClassMapping(Map.of(ORDER_REASSIGNED_TYPE_ID, OrderReassignedEvent.class));
        classMapper.setTrustedPackages("com.warehouse.notification.dto");

        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter(objectMapper);
        converter.setClassMapper(classMapper);
        return converter;
    }
}
