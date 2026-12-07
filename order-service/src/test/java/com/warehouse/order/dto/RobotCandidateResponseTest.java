package com.warehouse.order.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RobotCandidateResponseTest {

    @Test
    void deserializesRobotServiceCoordinates() throws Exception {
        String payload = """
                {
                  "id": 3,
                  "status": "IDLE",
                  "currentOrderId": null,
                  "batteryLevel": 80,
                  "xPos": 0,
                  "yPos": 0
                }
                """;

        ObjectMapper objectMapper = new ObjectMapper()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        RobotCandidateResponse robot = objectMapper.readValue(payload, RobotCandidateResponse.class);

        assertEquals(Integer.valueOf(0), robot.getXPos());
        assertEquals(Integer.valueOf(0), robot.getYPos());
    }
}
