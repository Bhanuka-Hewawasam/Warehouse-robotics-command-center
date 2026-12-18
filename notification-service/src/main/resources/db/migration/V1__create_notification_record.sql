CREATE TABLE notification_record (
    event_id VARCHAR(36) NOT NULL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    old_robot_id BIGINT NOT NULL,
    new_robot_id BIGINT NOT NULL,
    order_status VARCHAR(32) NOT NULL,
    event_occurred_at TIMESTAMP(6) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL
);

CREATE INDEX idx_notification_order_received
    ON notification_record (order_id, received_at);
