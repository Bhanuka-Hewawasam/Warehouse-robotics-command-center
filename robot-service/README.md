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

### Update position + battery (simulates the movement engine ticking)
```
PATCH /api/robots/1/position?xPos=5&yPos=3&batteryLevel=87
```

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

## Phase 2: Robot Simulation Engine

When the service starts, Spring runs the simulation every two seconds. Each tick:

1. Finds robots with status `MOVING`.
2. Moves each one grid step in the positive X direction (`xPos + 1`); `yPos` stays unchanged.
3. Decreases its battery by one percentage point, without going below zero.
4. Changes its status to `CHARGING` if the new battery level is below 15%.
5. Saves the changes to the robot-service MySQL database and logs the movement.

To try it, create a robot with a battery level above 15, then change its status to
`MOVING`. For example, from PowerShell:

```powershell
curl.exe -X POST http://localhost:8081/api/robots `
  -H "Content-Type: application/json" `
  -d '{"name":"Robot-Sim-01","xPos":0,"yPos":0,"batteryLevel":30}'
```

Copy the `id` from the response and set the robot to `MOVING`:

```powershell
curl.exe -X PATCH "http://localhost:8081/api/robots/1/status?status=MOVING"
```

Replace `1` with the returned robot ID. Read the robot after a few seconds to see
its X coordinate increase and its battery decrease:

```powershell
curl.exe http://localhost:8081/api/robots/1
```

Replace `1` here too. The response includes the updated `xPos`, `batteryLevel`,
and `status`. The service console logs each movement and logs when a robot
switches to `CHARGING`.

This is deliberately a basic demonstration: without order coordinates or a
warehouse map, the simulation cannot choose a destination, plan a route, or
know when a delivery is complete. Robot-service does not read order-service's
database; a later change can obtain order coordinates through an order-service
API. `order-service` remains a separate service and is not changed in this phase.
