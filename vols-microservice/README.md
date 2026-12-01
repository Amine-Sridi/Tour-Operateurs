# Vols Microservice

Manages flights (number, available seats, price per seat) with basic CRUD.
Part of the Tour Opérateur project.

- Java 17, Spring Boot 3, Spring Data JPA, H2 (in-memory)
- Port: **8083**

## Run

```bash
mvn spring-boot:run
```

Requires `JAVA_HOME` to point to a JDK 17.

- Swagger UI: http://localhost:8083/swagger-ui.html
- H2 console: http://localhost:8083/h2-console (JDBC URL: `jdbc:h2:mem:volsdb`, user `sa`, no password)

Three sample flights are loaded at startup from `data.sql`: `TU712`, `TU214`, `AF1145`.

## Endpoints

Base URL: `http://localhost:8083/api/v1/vols`

| Method | Path | Body / query | Response |
|---|---|---|---|
| POST | `/api/v1/vols` | `{ "numero", "nombreSiegesDisponibles", "prix" }` | `201` + `Location` |
| GET | `/api/v1/vols` | `?siegesMin=` (optional) | `200` list |
| GET | `/api/v1/vols/{numero}` | — | `200` |
| PUT | `/api/v1/vols/{numero}` | `{ "nombreSiegesDisponibles", "prix" }` | `200` |
| DELETE | `/api/v1/vols/{numero}` | — | `204` |

## Examples

```bash
# Create
curl -X POST http://localhost:8083/api/v1/vols \
  -H "Content-Type: application/json" \
  -d '{"numero":"BJ555","nombreSiegesDisponibles":60,"prix":180.00}'

# List (seats >= 100)
curl "http://localhost:8083/api/v1/vols?siegesMin=100"

# Read
curl http://localhost:8083/api/v1/vols/BJ555

# Update
curl -X PUT http://localhost:8083/api/v1/vols/BJ555 \
  -H "Content-Type: application/json" \
  -d '{"nombreSiegesDisponibles":55,"prix":175.50}'

# Delete
curl -X DELETE http://localhost:8083/api/v1/vols/BJ555
```

## Project structure

```
src/main/java/tn/enit/touroperateur/vols
├── VolsApplication.java
├── entity/Vol.java
├── repository/VolRepository.java
├── dto/          CreateVolRequest, UpdateVolRequest, VolResponse
├── service/VolService.java
└── controller/VolController.java
```

## Not included yet

- Seat endpoints from the spec: `disponibilite`, `reserver`, `liberer`
- Error handling and input validation
- Tests

Full specification: [`../docs/04-microservice-vols.md`](../docs/04-microservice-vols.md)
