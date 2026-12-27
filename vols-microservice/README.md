# Vols Microservice

Manages flights (number, available seats, price per seat): CRUD, availability check, and seat booking with its undo.
Part of the Tour Opérateur project. The tour orchestrator (`tour-service`) calls it from its booking saga.

- Java 17, Spring Boot 3, Spring Data JPA, H2 (in-memory)
- Port: **8083**

## Run

```bash
mvn spring-boot:run
```

Requires `JAVA_HOME` to point to a JDK 17.

- Swagger UI: http://localhost:8083/swagger-ui.html
- H2 console: http://localhost:8083/h2-console (JDBC URL: `jdbc:h2:mem:volsdb`, user `sa`, no password)
- Health: http://localhost:8083/health/live and http://localhost:8083/health/ready

Three sample flights are loaded at startup from `data.sql`: `TU712`, `TU214`, `AF1145`.

## Endpoints

Base URL: `http://localhost:8083/api/v1`

| Method | Path | Body / query | Success | Refusals |
|---|---|---|---|---|
| POST | `/vols` | `{ "numero", "nombreSiegesDisponibles", "prix" }` | `201` + `Location` | 400, 409 |
| GET | `/vols` | `?siegesMin=` (optional) | `200` list | 400 |
| GET | `/vols/{numero}` | — | `200` | 404 |
| PUT | `/vols/{numero}` | `{ "nombreSiegesDisponibles", "prix" }` | `200` | 400, 404, 409 |
| DELETE | `/vols/{numero}` | — | `204` | 404 |
| GET | `/vols/{numero}/disponibilite` | `?sieges=n` | `200` | 400, 404 |
| POST | `/vols/{numero}/reserver` | `{ "nombreSieges" }` | `200` | 400, 404, 409, 422 |
| POST | `/vols/{numero}/liberer` | `{ "nombreSieges" }` | `200` | 400, 404, 409 |

`disponibilite` answers `200` with `"disponible": false` when seats are missing: it is a question, not a refusal.

## Errors

Every error has the same JSON body as the hotel service: `timestamp, status, error, code, message, path, details`.
A `4xx` means nothing was changed.

| Status | `code` | When |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Invalid field, parameter or header; `details` lists each one |
| 400 | `MALFORMED_REQUEST` | Unreadable JSON |
| 400 | `MISSING_PARAMETER`, `INVALID_PARAMETER` | Query parameter absent or of the wrong type |
| 404 | `VOL_NOT_FOUND` | Unknown flight |
| 409 | `VOL_ALREADY_EXISTS` | `numero` already used |
| 409 | `IDEMPOTENCY_KEY_REUSED` | Key already used for a different operation |
| 409 | `CONCURRENT_MODIFICATION`, `DATA_INTEGRITY_VIOLATION` | Two simultaneous writes: nothing was applied, retry |
| 422 | `SIEGES_INSUFFISANTS` | Not enough seats left |

## Patterns

| Pattern | Where | Why |
|---|---|---|
| Idempotent write | `Idempotency-Key` header (optional, 100 characters at most), `idempotence/` | A request repeated after a timeout is applied once. The key is stored in the same transaction as the seats. |
| Compensation | `liberer` undoes `reserver` | The saga gives the seats back when a later step fails |
| Optimistic locking | `@Version` on `Vol` | Two simultaneous bookings never sell the same seat |
| Correlation id | `X-Correlation-Id`, `CorrelationFilter` | One booking can be followed in the logs of all services |
| Health checks | `/health/live`, `/health/ready` | Used by Docker Compose |

## Examples

```bash
# Create
curl -X POST http://localhost:8083/api/v1/vols \
  -H "Content-Type: application/json" \
  -d '{"numero":"BJ555","nombreSiegesDisponibles":60,"prix":180.00}'

# Check 2 seats
curl "http://localhost:8083/api/v1/vols/BJ555/disponibilite?sieges=2"

# Book 2 seats: run it twice, only 2 seats are taken
curl -X POST http://localhost:8083/api/v1/vols/BJ555/reserver \
  -H "Content-Type: application/json" -H "Idempotency-Key: demo-1" \
  -d '{"nombreSieges":2}'

# Give them back
curl -X POST http://localhost:8083/api/v1/vols/BJ555/liberer \
  -H "Content-Type: application/json" -H "Idempotency-Key: demo-1-undo" \
  -d '{"nombreSieges":2}'
```

## Tests

```bash
mvn test
```

- `ContratVolsTest`: contract with the orchestrator, over real HTTP, including simultaneous bookings
- `VolsNominalTest`: one test per nominal case UC-V1 to UC-V8, key length and OpenAPI status codes

## Project structure

```
src/main/java/tn/enit/touroperateur/vols
├── VolsApplication.java
├── controller/     VolController
├── service/        VolService
├── repository/     VolRepository
├── entity/         Vol
├── dto/            requests and responses
├── exception/      business exceptions, ErrorResponse, GlobalExceptionHandler
├── idempotence/    Idempotence, RequeteTraitee
└── observabilite/  CorrelationFilter, HealthController
```

Specifications: [`04-microservice-vols.md`](../docs/04-microservice-vols.md) and [`05-vols-integration.md`](../docs/05-vols-integration.md)
