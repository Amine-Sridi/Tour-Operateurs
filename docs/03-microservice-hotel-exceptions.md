# Microservice **Hôtel** — Part B: **Exceptions** (validation & error handling)

> **Owner:** Colleague 2B · **Branch:** `feature/hotel-exceptions` · **Port:** `8082`
> **Scope:** Everything that can go wrong in the **hotel** service: business exceptions, business-rule checks, input validation, the global error handler, concurrency protection and the error tests. You build **on top of** hôtel-core (doc `02`, Colleague 2A). You do **not** change any path, field name or success response of the contract.

---

## 0. Shared conventions (identical in the 4 docs)

| Item | Convention |
|---|---|
| Stack | Java 17, Spring Boot 3.x, Spring Web, Spring Data JPA, H2 (dev) / MySQL, `springdoc-openapi` |
| Style | REST + JSON, base path **`/api/v1`** |
| Ports | `tour-operateur` (orchestrator, later) **8080** · `paiement` **8081** · `hotel` **8082** · `vols` **8083** |
| Root package | `tn.enit.touroperateur.<service>` → `.entity`, `.repository`, `.dto`, `.mapper`, `.service`, `.service.impl`, `.controller` |
| Live contract | OpenAPI at `/v3/api-docs`, Swagger UI at `/swagger-ui.html`. **This file is the contract until the code exists**; any change to a path, field name or type must be agreed by the team. |
| Money | `BigDecimal`, scale 2, sent as JSON number (`250.00`) |
| Write methods | `@Transactional` on every method that modifies data |
| Branches | `feature/paiement`, `feature/hotel-core`, `feature/hotel-exceptions`, `feature/vols` → PR into `develop` → `main` |

### Scope of this phase

| Member | Builds |
|---|---|
| Paiement | CRUD + web service endpoints (basics only) |
| Vols | CRUD + web service endpoints (basics only) |
| Hôtel — core | CRUD + web service endpoints (basics only) |
| Hôtel — exceptions | Exceptions, input validation and error responses **of the hotel service**, on top of hôtel-core |

Error handling for Paiement and Vols is **out of scope** for now. They only implement the nominal (happy-path) behaviour. Once the hotel exceptions are done, the other services can reuse the same pattern.

### HTTP status codes used in this phase

| Code | When |
|---|---|
| `200 OK` | Read, update or business operation done |
| `201 Created` | Resource created (+ `Location` header) |
| `204 No Content` | Delete done |

### How the orchestrator will chain the services (later)

```
1. GET  vols:8083     /api/v1/vols/{numero}/disponibilite?sieges=n          → disponible, prixTotal
2. GET  hotel:8082    /api/v1/chambres/{id}/disponibilite?chambres=k        → disponible, prixTotal
3. GET  paiement:8081 /api/v1/comptes/{numero}/solde-suffisant?montant=m    → suffisant
4. POST paiement:8081 /api/v1/comptes/{numero}/debit    {montant = m, reference = bookingRef}
5. POST vols:8083     /api/v1/vols/{numero}/reserver    {nombreSieges = n}
6. POST hotel:8082    /api/v1/chambres/{id}/reserver    {nombreChambres = k}
Undo (compensation) endpoints, already part of the basics:
 - POST paiement .../credit   (refund, same reference)
 - POST vols     .../liberer
 - POST hotel    .../liberer
```
The **check** endpoints (1–3) always answer `200` with a boolean, so the orchestrator can decide before changing anything, even without exception handling.

---

## 1. What you build on (from hôtel-core, doc 02)

| Endpoint | Method | Core service method |
|---|---|---|
| H1 `POST /chambres` | `ChambreController.create` | `ChambreServiceImpl.create(ChambreRequest)` |
| H2 `GET /chambres?capaciteMin=` | `getAll` | `findAll(Integer capaciteMin)` |
| H3 `GET /chambres/{id}` | `getOne` | `findById(Long id)` |
| H4 `PUT /chambres/{id}` | `update` | `update(Long id, ChambreRequest)` |
| H5 `DELETE /chambres/{id}` | `delete` | `delete(Long id)` |
| H6 `GET /chambres/{id}/disponibilite?chambres=&personnes=` | `disponibilite` | `verifierDisponibilite(Long, int, Integer)` |
| H7 `POST /chambres/{id}/reserver` | `reserver` | `reserver(Long, ReservationChambreRequest)` |
| H8 `POST /chambres/{id}/liberer` | `liberer` | `liberer(Long, LiberationChambreRequest)` |

Entity `Chambre(id, type, capacite, nombreDisponible, prix)`; every lookup goes through `private Chambre findChambre(Long id)`.

**Without your work**, an unknown id gives a `500` (`NoSuchElementException`), a reservation larger than the stock makes `nombreDisponible` negative, and bad input is saved as-is. Your job is to turn each of these into a clear, documented error.

---

## 2. Class diagram (core + your additions)

Legend: classes marked `«2B»` are **yours**; the others belong to hôtel-core and you only make small edits to them (section 8).

```mermaid
classDiagram
    direction LR

    class Chambre {
        <<Entity>>
        -Long id
        -String type
        -int capacite
        -int nombreDisponible
        -BigDecimal prix
        -Long version
    }
    class ChambreRepository {
        <<interface>>
        +findByType(String type) Optional~Chambre~
        +findByCapaciteGreaterThanEqual(int capacite) List~Chambre~
        +existsByType(String type) boolean
        +existsByTypeAndIdNot(String type, Long id) boolean
    }
    class ChambreServiceImpl {
        -ChambreRepository repository
        -ChambreMapper mapper
        -ChambreValidator validator
        -findChambre(Long id) Chambre
    }
    class ChambreController {
        <<RestController>>
    }

    class ChambreValidator {
        <<Component>>
        +assertTypeUnique(String type) void
        +assertTypeUniqueForUpdate(Long id, String type) void
        +assertDisponibilite(Chambre c, int nombreChambres) void
        +assertCapacite(Chambre c, int nombreChambres, Integer nombrePersonnes) void
    }
    <<2B>> ChambreValidator

    class BusinessException {
        <<abstract>>
        -HttpStatus status
        -String code
        +getStatus() HttpStatus
        +getCode() String
    }
    <<2B>> BusinessException
    class ChambreNotFoundException
    <<2B>> ChambreNotFoundException
    class ChambreTypeAlreadyExistsException
    <<2B>> ChambreTypeAlreadyExistsException
    class ChambresIndisponiblesException
    <<2B>> ChambresIndisponiblesException
    class CapaciteInsuffisanteException
    <<2B>> CapaciteInsuffisanteException

    class GlobalExceptionHandler {
        <<RestControllerAdvice>>
        +handleBusiness(BusinessException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleValidation(MethodArgumentNotValidException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleConstraint(ConstraintViolationException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleNotReadable(HttpMessageNotReadableException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleTypeMismatch(MethodArgumentTypeMismatchException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleMissingParam(MissingServletRequestParameterException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleOptimisticLock(OptimisticLockingFailureException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleDataIntegrity(DataIntegrityViolationException, HttpServletRequest) ResponseEntity~ErrorResponse~
        +handleAny(Exception, HttpServletRequest) ResponseEntity~ErrorResponse~
    }
    <<2B>> GlobalExceptionHandler
    class ErrorResponse {
        <<record>>
        Instant timestamp
        int status
        String error
        String code
        String message
        String path
        List~FieldErrorDetail~ details
    }
    <<2B>> ErrorResponse
    class FieldErrorDetail {
        <<record>>
        String field
        String message
    }
    <<2B>> FieldErrorDetail

    ChambreController --> ChambreServiceImpl
    ChambreServiceImpl --> ChambreRepository
    ChambreServiceImpl --> ChambreValidator
    ChambreValidator --> ChambreRepository
    ChambreRepository ..> Chambre
    BusinessException <|-- ChambreNotFoundException
    BusinessException <|-- ChambreTypeAlreadyExistsException
    BusinessException <|-- ChambresIndisponiblesException
    BusinessException <|-- CapaciteInsuffisanteException
    ChambreServiceImpl ..> ChambreNotFoundException : throws
    ChambreValidator ..> ChambreTypeAlreadyExistsException : throws
    ChambreValidator ..> ChambresIndisponiblesException : throws
    ChambreValidator ..> CapaciteInsuffisanteException : throws
    GlobalExceptionHandler ..> BusinessException : catches
    GlobalExceptionHandler ..> ErrorResponse : returns
    ErrorResponse --> FieldErrorDetail
```

New packages: `tn.enit.touroperateur.hotel.exception` and `tn.enit.touroperateur.hotel.validation`.

---

## 3. Error response format (contract for the orchestrator)

Every error from the hotel service has this body. The orchestrator will read `code` to decide what to do. Paiement and Vols will copy this format later.

```json
{
  "timestamp": "2026-12-01T10:15:30Z",
  "status": 422,
  "error": "Unprocessable Entity",
  "code": "CHAMBRES_INDISPONIBLES",
  "message": "Chambre 4 (SUITE): 3 demandées, 2 disponibles",
  "path": "/api/v1/chambres/4/reserver",
  "details": []
}
```
`details` is only filled for `VALIDATION_ERROR`:
```json
"details": [ { "field": "capacite", "message": "must be greater than or equal to 1" },
             { "field": "prix",     "message": "must be greater than or equal to 0" } ]
```

### Error status codes

| Code | Meaning |
|---|---|
| `400 Bad Request` | Invalid input (validation, malformed JSON, wrong parameter type, missing parameter) |
| `404 Not Found` | Room category does not exist |
| `409 Conflict` | Duplicate `type`, concurrent modification, DB constraint |
| `422 Unprocessable Entity` | Valid request refused by a business rule (stock or capacity) |
| `500 Internal Server Error` | Unexpected error (logged, generic message returned) |

---

## 4. Exceptions catalogue

### Business exceptions (yours, all extend `BusinessException`)

| Exception (constructor) | HTTP | `code` | Thrown by | Condition |
|---|---|---|---|---|
| `ChambreNotFoundException(Long id)` | 404 | `CHAMBRE_NOT_FOUND` | `ChambreServiceImpl.findChambre` | no row with that id |
| `ChambreTypeAlreadyExistsException(String type)` | 409 | `CHAMBRE_TYPE_ALREADY_EXISTS` | `ChambreValidator.assertTypeUnique*` | `type` already used by another row |
| `ChambresIndisponiblesException(Long id, String type, int demandees, int disponibles)` | 422 | `CHAMBRES_INDISPONIBLES` | `ChambreValidator.assertDisponibilite` | `nombreDisponible < nombreChambres` |
| `CapaciteInsuffisanteException(Long id, int capacite, int nombreChambres, int nombrePersonnes)` | 422 | `CAPACITE_INSUFFISANTE` | `ChambreValidator.assertCapacite` | `capacite × nombreChambres < nombrePersonnes` |

### Framework exceptions (mapped by your handler)

| Exception | HTTP | `code` | Typical cause |
|---|---|---|---|
| `MethodArgumentNotValidException` | 400 | `VALIDATION_ERROR` | `@Valid` body fails (blank type, capacite 0, negative price…) |
| `ConstraintViolationException` | 400 | `VALIDATION_ERROR` | `@Validated` query param fails (`?chambres=0`) |
| `HttpMessageNotReadableException` | 400 | `MALFORMED_REQUEST` | broken JSON, `"capacite": "deux"` |
| `MethodArgumentTypeMismatchException` | 400 | `INVALID_PARAMETER` | `/chambres/abc` |
| `MissingServletRequestParameterException` | 400 | `MISSING_PARAMETER` | `/disponibilite` without `chambres` |
| `OptimisticLockingFailureException` | 409 | `CONCURRENT_MODIFICATION` | two reservations on the same row at the same time |
| `DataIntegrityViolationException` | 409 | `DATA_INTEGRITY_VIOLATION` | race on the unique `type` (safety net) |
| `Exception` | 500 | `INTERNAL_ERROR` | anything else |

---

## 5. Endpoints with their error responses (contract extension)

Success responses are unchanged from doc 02.

| # | Endpoint | Possible errors |
|---|---|---|
| H1 | `POST /chambres` | 400 `VALIDATION_ERROR` / `MALFORMED_REQUEST`, 409 `CHAMBRE_TYPE_ALREADY_EXISTS` |
| H2 | `GET /chambres?capaciteMin=` | 400 `VALIDATION_ERROR` / `INVALID_PARAMETER` |
| H3 | `GET /chambres/{id}` | 400 `INVALID_PARAMETER`, 404 `CHAMBRE_NOT_FOUND` |
| H4 | `PUT /chambres/{id}` | 400 `VALIDATION_ERROR` / `MALFORMED_REQUEST` / `INVALID_PARAMETER`, 404, 409 `CHAMBRE_TYPE_ALREADY_EXISTS` / `CONCURRENT_MODIFICATION` |
| H5 | `DELETE /chambres/{id}` | 400 `INVALID_PARAMETER`, 404 |
| H6 | `GET /chambres/{id}/disponibilite` | 400 `VALIDATION_ERROR` / `MISSING_PARAMETER` / `INVALID_PARAMETER`, 404. **Never 422**: "not enough" is answered with `disponible: false` |
| H7 | `POST /chambres/{id}/reserver` | 400 `VALIDATION_ERROR` / `MALFORMED_REQUEST`, 404, 422 `CHAMBRES_INDISPONIBLES` / `CAPACITE_INSUFFISANTE`, 409 `CONCURRENT_MODIFICATION` |
| H8 | `POST /chambres/{id}/liberer` | 400 `VALIDATION_ERROR` / `MALFORMED_REQUEST`, 404, 409 `CONCURRENT_MODIFICATION` |

---

## 6. Exception cases per CRUD operation

| Case | Operation | Trigger | Expected behaviour |
|---|---|---|---|
| EX-H1a | Create | `type` already exists | nothing saved → 409 `CHAMBRE_TYPE_ALREADY_EXISTS` |
| EX-H1b | Create | missing / invalid field | nothing saved → 400 `VALIDATION_ERROR` + `details` per field |
| EX-H2 | List | `capaciteMin` negative or not a number | 400 |
| EX-H3 | Read | unknown id | 404 `CHAMBRE_NOT_FOUND` |
| EX-H4a | Update | unknown id | 404, nothing changed |
| EX-H4b | Update | new `type` used by **another** row | 409, nothing changed (keeping its **own** type is OK) |
| EX-H4c | Update | invalid field | 400 |
| EX-H4d | Update | row modified by someone else meanwhile | 409 `CONCURRENT_MODIFICATION` |
| EX-H5 | Delete | unknown id | 404 |
| EX-H6a | Availability | unknown id | 404 |
| EX-H6b | Availability | `chambres` missing / ≤ 0, `personnes` ≤ 0 | 400 |
| EX-H7a | Reserve | unknown id | 404 |
| EX-H7b | Reserve | `nombreChambres > nombreDisponible` | stock unchanged → 422 `CHAMBRES_INDISPONIBLES` |
| EX-H7c | Reserve | `nombrePersonnes > capacite × nombreChambres` | stock unchanged → 422 `CAPACITE_INSUFFISANTE` |
| EX-H7d | Reserve | `nombreChambres` missing / ≤ 0 | 400 |
| EX-H7e | Reserve | concurrent reservation on the same row | one succeeds, the other gets 409 |
| EX-H8a | Release | unknown id | 404 |
| EX-H8b | Release | `nombreChambres` missing / ≤ 0 | 400 |

Check order in `reserver`: **404 → 400 (already done by `@Valid`) → 422 stock → 422 capacity**.

---

## 7. Code to write

### 7.1 Exceptions

```java
package tn.enit.touroperateur.hotel.exception;

public abstract class BusinessException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    protected BusinessException(HttpStatus status, String code, String message) {
        super(message); this.status = status; this.code = code;
    }
    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}

public class ChambreNotFoundException extends BusinessException {
    public ChambreNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "CHAMBRE_NOT_FOUND", "Chambre " + id + " introuvable");
    }
}
public class ChambreTypeAlreadyExistsException extends BusinessException {
    public ChambreTypeAlreadyExistsException(String type) {
        super(HttpStatus.CONFLICT, "CHAMBRE_TYPE_ALREADY_EXISTS", "Le type de chambre '" + type + "' existe déjà");
    }
}
public class ChambresIndisponiblesException extends BusinessException {
    public ChambresIndisponiblesException(Long id, String type, int demandees, int disponibles) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CHAMBRES_INDISPONIBLES",
              "Chambre " + id + " (" + type + "): " + demandees + " demandées, " + disponibles + " disponibles");
    }
}
public class CapaciteInsuffisanteException extends BusinessException {
    public CapaciteInsuffisanteException(Long id, int capacite, int nombreChambres, int nombrePersonnes) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CAPACITE_INSUFFISANTE",
              nombreChambres + " chambre(s) de capacité " + capacite + " pour " + nombrePersonnes + " personnes");
    }
}

public record ErrorResponse(Instant timestamp, int status, String error, String code,
                            String message, String path, List<FieldErrorDetail> details) {}
public record FieldErrorDetail(String field, String message) {}
```

### 7.2 Business-rule validator

```java
package tn.enit.touroperateur.hotel.validation;

@Component @RequiredArgsConstructor
public class ChambreValidator {
    private final ChambreRepository repository;

    public void assertTypeUnique(String type);                                        // existsByType(type) → ChambreTypeAlreadyExistsException
    public void assertTypeUniqueForUpdate(Long id, String type);                      // existsByTypeAndIdNot(type, id) → ChambreTypeAlreadyExistsException
    public void assertDisponibilite(Chambre c, int nombreChambres);                   // c.nombreDisponible < n → ChambresIndisponiblesException
    public void assertCapacite(Chambre c, int nombreChambres, Integer nombrePersonnes); // p != null && capacite*n < p → CapaciteInsuffisanteException
}
```

### 7.3 Global exception handler

```java
package tn.enit.touroperateur.hotel.exception;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)                        ResponseEntity<ErrorResponse> handleBusiness(BusinessException ex, HttpServletRequest req);
    @ExceptionHandler(MethodArgumentNotValidException.class)          ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req);
    @ExceptionHandler(ConstraintViolationException.class)             ResponseEntity<ErrorResponse> handleConstraint(ConstraintViolationException ex, HttpServletRequest req);
    @ExceptionHandler(HttpMessageNotReadableException.class)          ResponseEntity<ErrorResponse> handleNotReadable(HttpMessageNotReadableException ex, HttpServletRequest req);
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)      ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest req);
    @ExceptionHandler(MissingServletRequestParameterException.class)  ResponseEntity<ErrorResponse> handleMissingParam(MissingServletRequestParameterException ex, HttpServletRequest req);
    @ExceptionHandler(OptimisticLockingFailureException.class)        ResponseEntity<ErrorResponse> handleOptimisticLock(OptimisticLockingFailureException ex, HttpServletRequest req);
    @ExceptionHandler(DataIntegrityViolationException.class)          ResponseEntity<ErrorResponse> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest req);
    @ExceptionHandler(Exception.class)                                ResponseEntity<ErrorResponse> handleAny(Exception ex, HttpServletRequest req); // log.error, generic message

    private ResponseEntity<ErrorResponse> build(HttpStatus status, String code, String message,
                                                HttpServletRequest req, List<FieldErrorDetail> details);
}
```
Add `spring.mvc.problemdetails.enabled: false` in `application.yml` so Spring doesn't use its own error format.

---

## 8. Edits to hôtel-core files (after 2A's PR is merged)

| File | Change |
|---|---|
| `pom.xml` | add `spring-boot-starter-validation` |
| `entity/Chambre` | add `@Version private Long version;` (optimistic locking) |
| `data.sql` | add `version` column with value `0` to each insert |
| `repository/ChambreRepository` | add `boolean existsByType(String type);` and `boolean existsByTypeAndIdNot(String type, Long id);` |
| `service/impl/ChambreServiceImpl` | inject `ChambreValidator`; `findChambre`: `orElseThrow(() -> new ChambreNotFoundException(id))` |
| ″ `create` | first line: `validator.assertTypeUnique(req.type());` |
| ″ `update` | after `findChambre`: `validator.assertTypeUniqueForUpdate(id, req.type());` |
| ″ `reserver` | after `findChambre`: `validator.assertDisponibilite(c, n);` then `validator.assertCapacite(c, n, p);` |
| `controller/ChambreController` | `@Validated` on the class; `@Valid` on every `@RequestBody`; `@Positive` on `chambres`, `personnes`; `@PositiveOrZero` on `capaciteMin` |
| `dto/*` | Bean Validation annotations (section 9) |

These are small edits in files you don't own: tell 2A before you push them, and rebase on `develop` first.

---

## 9. Bean Validation on the DTOs

```java
public record ChambreRequest(
    @NotBlank @Pattern(regexp = "^[A-Z_]{3,30}$") String type,
    @NotNull @Min(1) @Max(10)                     Integer capacite,
    @NotNull @PositiveOrZero                      Integer nombreDisponible,
    @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal prix) {}

public record ReservationChambreRequest(
    @NotNull @Positive Integer nombreChambres,
    @Positive          Integer nombrePersonnes) {}      // optional

public record LiberationChambreRequest(
    @NotNull @Positive Integer nombreChambres) {}
```

---

## 10. Test matrix (one test per line)

Seed: `1 SIMPLE (cap 1, 10 dispo)`, `2 DOUBLE (cap 2, 15)`, `3 TRIPLE (cap 3, 6)`, `4 SUITE (cap 4, 2)`.

| # | Request | Expected status | Expected `code` |
|---|---|---|---|
| T1 | `GET /chambres/999` | 404 | `CHAMBRE_NOT_FOUND` |
| T2 | `PUT /chambres/999` (valid body) | 404 | `CHAMBRE_NOT_FOUND` |
| T3 | `DELETE /chambres/999` | 404 | `CHAMBRE_NOT_FOUND` |
| T4 | `GET /chambres/999/disponibilite?chambres=1` | 404 | `CHAMBRE_NOT_FOUND` |
| T5 | `POST /chambres/999/reserver {"nombreChambres":1}` | 404 | `CHAMBRE_NOT_FOUND` |
| T6 | `POST /chambres/999/liberer {"nombreChambres":1}` | 404 | `CHAMBRE_NOT_FOUND` |
| T7 | `POST /chambres` with `"type":"DOUBLE"` | 409 | `CHAMBRE_TYPE_ALREADY_EXISTS` |
| T8 | `PUT /chambres/1` with `"type":"DOUBLE"` | 409 | `CHAMBRE_TYPE_ALREADY_EXISTS` |
| T9 | `PUT /chambres/1` keeping `"type":"SIMPLE"` | 200 | — (must **not** fail) |
| T10 | `POST /chambres/4/reserver {"nombreChambres":3}` | 422 | `CHAMBRES_INDISPONIBLES`, stock still 2 |
| T11 | `POST /chambres/2/reserver {"nombreChambres":1,"nombrePersonnes":3}` | 422 | `CAPACITE_INSUFFISANTE`, stock still 15 |
| T12 | `POST /chambres/2/reserver {"nombreChambres":2}` | 200 | — (no `nombrePersonnes` is OK) |
| T13 | `GET /chambres/4/disponibilite?chambres=3` | 200 | — `disponible: false` (never 422) |
| T14 | `POST /chambres` with `"type":""` | 400 | `VALIDATION_ERROR`, `details[0].field = "type"` |
| T15 | `POST /chambres` with `"capacite":0` | 400 | `VALIDATION_ERROR` |
| T16 | `POST /chambres` with `"nombreDisponible":-1` | 400 | `VALIDATION_ERROR` |
| T17 | `POST /chambres` with `"prix":-5` | 400 | `VALIDATION_ERROR` |
| T18 | `POST /chambres/1/reserver {"nombreChambres":0}` | 400 | `VALIDATION_ERROR` |
| T19 | `POST /chambres/1/liberer {}` | 400 | `VALIDATION_ERROR` |
| T20 | `GET /chambres/1/disponibilite?chambres=0` | 400 | `VALIDATION_ERROR` |
| T21 | `GET /chambres?capaciteMin=-1` | 400 | `VALIDATION_ERROR` |
| T22 | `GET /chambres/1/disponibilite` (no `chambres`) | 400 | `MISSING_PARAMETER` |
| T23 | `GET /chambres/abc` | 400 | `INVALID_PARAMETER` |
| T24 | `POST /chambres` with `{"capacite":"deux"}` or broken JSON | 400 | `MALFORMED_REQUEST` |
| T25 | Save a `Chambre` with a stale `version` | 409 | `CONCURRENT_MODIFICATION` |
| T26 | Every error body has `timestamp, status, error, code, message, path` | — | — |

Tools: `@WebMvcTest(ChambreController.class)` + `MockMvc` for T14–T24, Mockito unit tests for `ChambreValidator`, `@SpringBootTest` + `MockMvc` for T1–T13 and T25.

---

## 11. Work plan & checklist

You can start **before** hôtel-core is finished: sections 7.1–7.3 are new files that don't touch 2A's code.

- [ ] Branch `feature/hotel-exceptions` from `develop`
- [ ] Exceptions, `ErrorResponse`, `FieldErrorDetail` (7.1)
- [ ] `GlobalExceptionHandler` (7.3)
- [ ] When 2A merges hôtel-core: rebase on `develop`
- [ ] `ChambreValidator` (7.2) + its unit tests
- [ ] Edits to core files (section 8) and DTO annotations (section 9)
- [ ] Test matrix T1 … T26 green, and 2A's nominal tests still green
- [ ] Swagger UI shows the error responses (optional: `@ApiResponse` annotations)
- [ ] PR → `develop`; share section 3 (error format) with Paiement and Vols for later
