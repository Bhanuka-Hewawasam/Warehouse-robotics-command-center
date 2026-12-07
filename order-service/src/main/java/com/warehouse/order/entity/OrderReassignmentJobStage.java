package com.warehouse.order.entity;

public enum OrderReassignmentJobStage {
    READY,
    CLAIM_REQUESTED,
    CANDIDATE_CLAIMED,
    ORDER_UPDATED,
    OLD_ROBOT_CLEARED
}
