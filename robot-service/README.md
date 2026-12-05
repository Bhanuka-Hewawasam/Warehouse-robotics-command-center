# Robot Service

The Robot Service owns robot records, including position, battery level, status,
and assigned order. It registers with Eureka as `robot-service` and exposes its
REST API directly and through the API Gateway.

## Project status

Phases 0, 1, and 2 are complete. The Robot Service, REST API, Eureka
registration, order assignment, one-step movement, and battery/status behavior
are implemented.

RabbitMQ is currently infrastructure only; this service does not publish or
consume events. Automatic order reassignment when a robot enters `CHARGING`,
the Notification Service, WebSocket/STOMP, the React dashboard, and
authentication are future work.

## Architecture

```text
API Client
   |
   v
API Gateway :8080 ------ Eureka Server :8761
   |                           ^
   | /api/robots/**            | service registration/discovery
   v                           |
Robot Service :8081 -----------+
   |
   v
Robot MySQL (host port :3307)

Order Service :8082 -- REST via Eureka --> Robot Service :8081
RabbitMQ :5672 / management UI :15672 (infrastructure only)
```

The Order Service owns delivery scheduling and the order's pickup/drop
coordinates. It requests a single robot movement step every two seconds for an
active delivery. The Robot Service updates only its own robot record and does
not read the Order database.

## Ports

| Component | Port | Purpose |
|---|---:|---|
| API Gateway | 8080 | Gateway access to `/api/robots/**` |
| Eureka Server | 8761 | Service registry and dashboard at `http://localhost:8761` |
| Robot Service | 8081 | Direct Robot REST API |
| Order Service | 8082 | Direct Order REST API |
| Robot MySQL | 3307 | Host port for the Robot database |
| Order MySQL | 3308 | Host port for the Order database |
| RabbitMQ | 5672 | AMQP broker; no event behavior is implemented yet |
| RabbitMQ Management UI | 15672 | `http://localhost:15672` |

Use the gateway URL `http://localhost:8080/api/robots` or the direct service
URL `http://localhost:8081/api/robots`.

## Start the services

Run commands from the repository root in separate terminals. Start the Docker
infrastructure and Eureka before the application services.

```powershell
docker-compose up -d
```

```powershell
mvn -f eureka-server\pom.xml spring-boot:run
```

```powershell
mvn -f robot-service\pom.xml spring-boot:run
```

```powershell
mvn -f order-service\pom.xml spring-boot:run
```

```powershell
mvn -f api-gateway\pom.xml spring-boot:run
```

Once running, `ROBOT-SERVICE` should appear on the Eureka dashboard at
`http://localhost:8761`.

## Robot movement and delivery workflow

The Order Service runs its delivery workflow every two seconds. It moves the
robot one cell per request, first changing X until the pickup/drop target X is
reached, then changing Y until the target is reached.

- An assigned robot moves toward the order's pickup coordinates.
- When it reaches pickup, the order changes from `ASSIGNED` to `IN_PROGRESS`
  and the robot changes to `DELIVERING`.
- The robot then moves toward the drop coordinates.
- When it reaches drop, the order changes to `COMPLETED`, the robot becomes
  `IDLE`, and `currentOrderId` is cleared.
- Battery decreases by one per movement and never drops below zero. Battery
  below 15% changes the robot status to `CHARGING`.
- There is no automatic reassignment when a robot enters `CHARGING`. The active
  order waits until reassignment is implemented.

Robot Service does not run its own movement timer; the Order Service requests
each step.

## REST API

Base path: `/api/robots`

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/robots` | Create a robot |
| `GET` | `/api/robots` | List robots; optional `?status=IDLE` filter |
| `GET` | `/api/robots/{id}` | Get one robot |
| `PATCH` | `/api/robots/{id}/status?status=CHARGING` | Change robot status |
| `PATCH` | `/api/robots/{id}/assign-order?orderId=42` | Assign an order to a robot |
| `PATCH` | `/api/robots/{id}/move-step` | Move one cell toward target coordinates |

The move-step endpoint expects a JSON body containing `targetX` and `targetY`:

```json
{"targetX":2,"targetY":1}
```

The robot must have an assigned order and be `MOVING` or `DELIVERING` to move.
Targets must be non-negative coordinates. Battery decreases only when the
robot moves; a robot at zero battery changes to `CHARGING` without moving.

Example PowerShell-compatible request to assign an order:

```powershell
curl.exe -X PATCH "http://localhost:8081/api/robots/1/assign-order?orderId=42"
```

Request one step directly:

```powershell
curl.exe -X PATCH http://localhost:8081/api/robots/1/move-step `
  -H "Content-Type: application/json" `
  -d '{"targetX":2,"targetY":1}'
```

## Tests

Run the Robot Service tests from the repository root:

```powershell
mvn -f robot-service\pom.xml test
```

Run Order Service workflow tests with the Java 27 Byte Buddy compatibility
workaround:

```powershell
mvn -f order-service\pom.xml test -DargLine="-Dnet.bytebuddy.experimental=true"
```
