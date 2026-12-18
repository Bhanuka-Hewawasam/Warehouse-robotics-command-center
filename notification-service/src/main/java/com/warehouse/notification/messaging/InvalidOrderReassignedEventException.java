package com.warehouse.notification.messaging;

public class InvalidOrderReassignedEventException extends RuntimeException {

    public InvalidOrderReassignedEventException(String message) {
        super(message);
    }

    public InvalidOrderReassignedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
