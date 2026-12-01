# Robot Service

Owns all robot state: position, battery level, status, assigned order.
Registers with Eureka as `robot-service` and is reachable through the API Gateway.

## Prerequisites

Before running this, make sure these are already running:
1. `docker-compose up -d` (from the `warehouse-robotics` root folder) — MySQL must be up
2. `eureka-server` — running on port 8761
3. `api-gateway` — running on port 8080 (optional for direct testing, required for gateway routing)

## How to run (IntelliJ)

1. `File → New → Module from Existing Sources` (or just open `robot-service` folder
   as its own window) and let Maven download dependencies
2. Run `RobotServiceApplication`
3. Console should show: `Started RobotServiceApplication` and Tomcat on port `8081`
4. Check Eureka dashboard (http://localhost:8761) — `ROBOT-SERVICE` should now be listed

## Database

On first run, Hibernate auto-creates the `robots` table inside the `robot_db`
database (MySQL container on port 3307). No manual SQL needed — `ddl-auto: update`
handles it.

## Testing the API (Postman or curl)

Both of these work — direct-to-service, or through the gateway:
- Direct: `http://localhost:8081/api/robots`
- Via Gateway: `http://localhost:8080/api/robots`

### Create a robot
```
POST /api/robots
Content-Type: application/json

{
  "name": "Robot-01",
  "xPos": 0,
  "yPos": 0,
  "batteryLevel": 100
}
```

### Get all robots
```
GET /api/robots
```

### Get all IDLE robots
```
GET /api/robots?status=IDLE
```

### Get one robot
```
GET /api/robots/1
```

### Manually update position + battery
```
PATCH /api/robots/1/position?xPos=5&yPos=3&batteryLevel=87
```

### Request one movement step toward a target
First assign an order to the robot. Assignment sets its status to `MOVING`:

```powershell
curl.exe -X PATCH "http://localhost:8081/api/robots/1/assign-order?orderId=42"
```

Then request one movement step:

```powershell
curl.exe -X PATCH http://localhost:8081/api/robots/1/move-step `
  -H "Content-Type: application/json" `
  -d '{"targetX":2,"targetY":2}'
```

The robot must have an assigned order and be `MOVING` or `DELIVERING`. Each
request moves it by one grid cell: X changes first until it reaches `targetX`,
then Y changes until it reaches `targetY`. Battery decreases by one only when
the robot moves. Targets must be non-negative coordinates. A robot at zero
battery is changed to `CHARGING` without moving; battery below 15% after a move
also changes its status to `CHARGING`.

Robot-service does not move robots on its own timer. The order-service
delivery workflow calls this endpoint every two seconds for active orders.

### Change status (e.g. force into CHARGING)
```
PATCH /api/robots/1/status?status=CHARGING
```

### Assign an order to a robot
```
PATCH /api/robots/1/assign-order?orderId=42
```

### Clear a robot's order (used during reassignment)
```
PATCH /api/robots/1/clear-order
```

### Delete a robot
```
DELETE /api/robots/1
```

## Phase 2: Robot movement

The order-service owns the scheduled delivery workflow and order coordinates.
Every two seconds it asks robot-service to move one grid cell toward the
pickup or drop target through `PATCH /api/robots/{id}/move-step`. Robot-service
updates only its own robot record and never reads the order-service database.
The movement endpoint applies the X-first Manhattan route and protects battery
from falling below zero; robots below 15% battery switch to `CHARGING`.
