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
| Phase 3 | In progress | Battery-low event handling, automatic robot reassignment, transactional event publication, and Notification Service inbox consumption |

### Future phases

These features are not implemented yet:

- WebSocket/STOMP updates
- React dashboard
- Authentication

RabbitMQ carries the Robot Service's battery-low event to the Order Service.
After a reassignment job completes, the Order Service publishes an
`OrderReassignedEvent` through a transactional outbox. The Notification Service
consumes that event from the durable `order.order-reassigned` queue and stores
one inbox record per event ID in its own database. It does not yet deliver
email/SMS/push notifications. WebSocket/STOMP updates are not implemented. The
API Gateway's `/ws/**` route remains a placeholder.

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

                 +-------------------------+
                 | Notification Service    |
                 | RabbitMQ consumer       |
                 +------------+------------+
                              |
                 +------------v------------+
                 | Notification MySQL     |
                 | host port :3309         |
                 +-------------------------+

                 +----------------------+
                 | Eureka Server :8761  |
                 | Service registry     |
                 +----------------------+

        +-------------------------+
        | RabbitMQ :5672          |
        | warehouse.events        |
        | order.order-reassigned  |
        +-------------------------+
        Robot Service publishes battery-low events.
        Order Service consumes them and publishes completed
        reassignment events through its outbox.
        Notification Service stores received reassignment events.
```

The Order Service finds and calls the Robot Service through Eureka. Each
service owns its own database. RabbitMQ carries battery-low events that trigger
robot reassignment and receives reassignment-completed events from the Order
Service outbox.

## Ports and local URLs

| Component | Port | Purpose |
|---|---:|---|
| API Gateway | 8080 | Gateway routes for robot and order REST APIs |
| Eureka Server | 8761 | Service registry and dashboard at `http://localhost:8761` |
| Robot Service | 8081 | Robot REST API |
| Order Service | 8082 | Order REST API |
| Robot MySQL | 3307 | Host port mapped to the Robot database container |
| Order MySQL | 3308 | Host port mapped to the Order database container |
| Notification MySQL | 3309 | Host port mapped to the Notification database container |
| RabbitMQ | 5672 | AMQP broker for battery-low and order-reassigned events |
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

5. Start Notification Service:

   ```powershell
   mvn -f notification-service\pom.xml spring-boot:run
   ```

6. Start API Gateway:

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

When a robot enters `CHARGING` with an active order, the Robot Service
publishes a battery-low event. The Order Service records and processes a
reassignment job, selects an eligible replacement robot, and transfers the
order while preserving its current delivery status. Once the job reaches
`COMPLETED` / `OLD_ROBOT_CLEARED`, the Order Service records an
`OrderReassignedEvent` in its database outbox in the same transaction as that
terminal job state. A scheduled publisher sends pending outbox events to the
durable `warehouse.events` exchange using the `order.reassigned` routing key
and marks them published only after RabbitMQ confirms a routed message.
Publication is at-least-once; consumers should deduplicate messages by
`eventId`. The Notification Service consumes from `order.order-reassigned`,
validates the stable `order-reassigned-event` type, and persists one inbox
record per event ID. Duplicate event IDs are acknowledged without creating
another record. Invalid messages and messages whose transient processing
retries are exhausted are copied, with failure metadata, to the durable
`notification.order-reassigned.failed` parking queue; the original is
acknowledged only after RabbitMQ confirms the parking publish. The parking
queue is not bound to `warehouse.events`, and the existing reassignment queue
has no dead-letter arguments. A parking-publish failure leaves the original
message eligible for redelivery.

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

Run the Order Service and Notification Service tests with the Java 27 Byte
Buddy compatibility workaround:

```powershell
mvn -f order-service\pom.xml test -DargLine="-Dnet.bytebuddy.experimental=true"
mvn -f notification-service\pom.xml test -DargLine="-Dnet.bytebuddy.experimental=true"
```

The Notification Service runs on JDK 27 and compiles to Java 17-compatible
bytecode, matching the existing services and Spring Boot 3.3.2's class-file
scanner compatibility.
