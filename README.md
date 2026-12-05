# Warehouse Robotics Command Center

A microservices backend for managing warehouse robots and delivery orders. The
current system supports robot registration, order-to-robot assignment, and a
scheduled delivery workflow that moves robots across a grid.

## Project status

| Phase | Status | What is included |
|---|---|---|
| Phase 0 | Complete | Eureka Discovery Server, API Gateway, Docker Compose infrastructure, separate Robot and Order MySQL databases, and RabbitMQ infrastructure |
| Phase 1 | Complete | Robot Service, Order Service, REST APIs, Eureka registration, and order-to-robot assignment through Eureka |
| Phase 2 | Complete | One-step robot movement, pickup/drop coordinates, scheduled order delivery workflow, and battery/status updates |

### Future phases

These features are not implemented yet:

- RabbitMQ event publishing and event-driven service behavior
- Automatic reassignment when a robot enters `CHARGING`
- Notification Service
- WebSocket/STOMP updates
- React dashboard
- Authentication

RabbitMQ is currently infrastructure only. It is available in Docker Compose,
but the services do not yet publish or consume RabbitMQ events. The API Gateway
configuration includes a `/ws/**` route placeholder; WebSocket/STOMP and a
Notification Service are not implemented.

## Current architecture

```text
                         +----------------------+
                         |  API Gateway :8080   |
                         | /api/robots/**       |
                         | /api/orders/**       |
                         +----------+-----------+
                                    |
                 +------------------+------------------+
                 |                                     |
        +--------v---------+                  +--------v---------+
        | Robot Service    |<-- REST + Eureka | Order Service    |
        | :8081            |                  | :8082            |
        +--------+---------+                  +--------+---------+
                 |                                     |
        +--------v---------+                  +--------v---------+
        | Robot MySQL      |                  | Order MySQL      |
        | host port :3307  |                  | host port :3308  |
        +------------------+                  +------------------+

                 +----------------------+
                 | Eureka Server :8761  |
                 | Service registry     |
                 +----------------------+

        RabbitMQ :5672 (AMQP) / :15672 (management UI)
        Infrastructure only; no event publishing/consuming yet.
```

The Order Service finds and calls the Robot Service through Eureka. Each
service owns its own database. RabbitMQ is not part of the current delivery
workflow.

## Ports and local URLs

| Component | Port | Purpose |
|---|---:|---|
| API Gateway | 8080 | Gateway routes for robot and order REST APIs |
| Eureka Server | 8761 | Service registry and dashboard at `http://localhost:8761` |
| Robot Service | 8081 | Robot REST API |
| Order Service | 8082 | Order REST API |
| Robot MySQL | 3307 | Host port mapped to the Robot database container |
| Order MySQL | 3308 | Host port mapped to the Order database container |
| RabbitMQ | 5672 | AMQP broker port; infrastructure only currently |
| RabbitMQ Management UI | 15672 | `http://localhost:15672` (local Compose credentials: `guest` / `guest`) |

Robot and Order APIs are available directly on their service ports and through
the gateway. The API paths stay the same; use port `8080` for gateway requests.

## Start the application

Run these commands from the repository root in separate terminals. Start the
infrastructure and Eureka before the application services.

1. Start MySQL and RabbitMQ:

   ```powershell
   docker-compose up -d
   ```

2. Start Eureka Server:

   ```powershell
   mvn -f eureka-server\pom.xml spring-boot:run
   ```

3. Start Robot Service:

   ```powershell
   mvn -f robot-service\pom.xml spring-boot:run
   ```

4. Start Order Service:

   ```powershell
   mvn -f order-service\pom.xml spring-boot:run
   ```

5. Start API Gateway:

   ```powershell
   mvn -f api-gateway\pom.xml spring-boot:run
   ```

The Eureka dashboard is at `http://localhost:8761`. RabbitMQ's local
management UI is at `http://localhost:15672`.

## Current order and robot workflow

The order lifecycle is:

```text
PENDING -> ASSIGNED -> IN_PROGRESS -> COMPLETED
```

1. A new order starts as `PENDING`.
2. Assigning a robot changes it to `ASSIGNED`; the Order Service locates and
   contacts the Robot Service through Eureka.
3. The Order Service checks active deliveries every two seconds and requests
   one movement step toward the pickup coordinates.
4. On reaching pickup, the order changes to `IN_PROGRESS` and the robot changes
   to `DELIVERING`.
5. The Order Service requests one movement step at a time toward the drop
   coordinates.
6. On reaching the drop, the order changes to `COMPLETED`, the robot returns to
   `IDLE`, and its `currentOrderId` is cleared.

Each movement request advances the robot by one grid cell. Movement is
Manhattan-style: X moves first until the target X coordinate is reached, then Y
moves toward the target. Battery decreases by one for each movement, never
falls below zero, and a robot with battery below 15% changes to `CHARGING`.

There is no automatic reassignment when a robot enters `CHARGING`. The active
order waits until reassignment is implemented; it does not automatically move
to another robot.

## REST API overview

All paths below work directly on the relevant service or through the API
Gateway. For example, the gateway robot API base is
`http://localhost:8080/api/robots`.

### Robot Service

Base path: `/api/robots` (`:8081` direct, `:8080` through the gateway)

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/robots` | Create a robot |
| `GET` | `/api/robots` | List robots; optional `?status=IDLE` filter |
| `GET` | `/api/robots/{id}` | Get a robot |
| `PATCH` | `/api/robots/{id}/status?status=CHARGING` | Update robot status |
| `PATCH` | `/api/robots/{id}/assign-order?orderId=42` | Assign an order to a robot |
| `PATCH` | `/api/robots/{id}/move-step` | Move one step toward target coordinates in the JSON body |

The move-step request body has `targetX` and `targetY` fields, for example:

```json
{"targetX":2,"targetY":1}
```

### Order Service

Base path: `/api/orders` (`:8082` direct, `:8080` through the gateway)

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/orders` | Create an order |
| `GET` | `/api/orders` | List orders; optional `?status=PENDING` filter |
| `GET` | `/api/orders/{id}` | Get an order |
| `PATCH` | `/api/orders/{id}/assign-robot?robotId=1` | Assign a robot through Eureka |
| `PATCH` | `/api/orders/{id}/status?status=IN_PROGRESS` | Update order status |

## Tests

Run the Robot Service tests from the repository root:

```powershell
mvn -f robot-service\pom.xml test
```

Run the Order Service workflow tests with the Java 27 Byte Buddy compatibility
workaround:

```powershell
mvn -f order-service\pom.xml test -DargLine="-Dnet.bytebuddy.experimental=true"
```
