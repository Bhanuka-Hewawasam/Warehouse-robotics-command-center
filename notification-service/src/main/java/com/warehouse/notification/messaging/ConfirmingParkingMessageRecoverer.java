package com.warehouse.notification.messaging;

import com.warehouse.notification.config.RabbitMqConfig;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class ConfirmingParkingMessageRecoverer implements MessageRecoverer {

    private static final long CONFIRM_TIMEOUT_SECONDS = 10;
    private static final int MAX_FAILURE_REASON_LENGTH = 2000;

    private final RabbitTemplate rabbitTemplate;

    public ConfirmingParkingMessageRecoverer(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void recover(Message message, Throwable cause) {
        String failureReason = failureReason(cause);
        Message parkedMessage = MessageBuilder.withBody(message.getBody())
                .copyProperties(message.getMessageProperties())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setHeader("notification-failure-reason", failureReason)
                .setHeader("notification-failure-class",
                        cause == null ? "UnknownFailure" : cause.getClass().getName())
                .setHeader("notification-failed-at", Instant.now().toString())
                .build();

        CorrelationData correlationData = new CorrelationData(UUID.randomUUID().toString());
        rabbitTemplate.send("", RabbitMqConfig.PARKING_QUEUE_NAME, parkedMessage, correlationData);
        awaitConfirmedParking(correlationData);
    }

    private void awaitConfirmedParking(CorrelationData correlationData) {
        try {
            CorrelationData.Confirm confirm = correlationData.getFuture()
                    .get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!confirm.isAck()) {
                throw new IllegalStateException("RabbitMQ did not confirm parking message: " + confirm.getReason());
            }
            if (correlationData.getReturned() != null) {
                throw new IllegalStateException(
                        "RabbitMQ returned parking message: " + correlationData.getReturned().getReplyText());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while awaiting parking queue publisher confirmation", ex);
        } catch (Exception ex) {
            if (ex instanceof IllegalStateException illegalStateException) {
                throw illegalStateException;
            }
            throw new IllegalStateException("Could not confirm publishing the failed message to parking queue", ex);
        }
    }

    private String failureReason(Throwable cause) {
        String reason = cause == null || cause.getMessage() == null
                ? (cause == null ? "Unknown failure" : cause.getClass().getSimpleName())
                : cause.getMessage();
        return reason.length() > MAX_FAILURE_REASON_LENGTH
                ? reason.substring(0, MAX_FAILURE_REASON_LENGTH)
                : reason;
    }
}
