# Microservice **Hôtel** — Integration with the tour orchestrator

> **Owner:** Chaima El Akremi · **Branch:** `integration/hotel` · **Folder:** `hotel-service-v2/` only
> **Goal:** make the service safe to call from the booking saga in `tour-service`. The code in sections 4 and 5 was compiled and run against `main` (commit `afc68d5`) and passes the test in section 6.

---

## 1. How to work on this file

- Start from an up-to-date `main`: `git checkout main && git pull && git checkout -b integration/hotel`.
- Change files **only inside `hotel-service-v2/`**. Nobody else edits that folder, so the merge has no conflict.
- Do not rename a path, a JSON field, an error `code` or a header: the orchestrator depends on them.
- Create the files of section 4, replace those of section 5, add the test of section 6, then run `mvn test`.
- If a file of section 5 has changed since commit `afc68d5`, keep your newer changes and apply only the differences.
- If a test fails, fix the service, not the test.

## 2. Why these changes

`hotel-service-v2` already has validation, business errors and optimistic locking. Two things are missing for the saga. On today's `main`:

| Situation | Today | Needed |
|---|---|---|
| Same `reserver` or `liberer` sent twice after a network timeout | applied twice | applied once |
| Unknown URL, or wrong HTTP method | 500 `INTERNAL_ERROR` | 404 and 405 |

`hotel-service/` (first version, same port 8082) is kept as history and is not used by the orchestrator. Do not change it.

## 3. Contract

Base URL `http://localhost:8082/api/v1`. All eight endpoints keep their paths, bodies and error codes.

| Method | Path | Change |
|---|---|---|
| `POST` | `/chambres/{id}/reserver` | `Idempotency-Key` |
| `POST` | `/chambres/{id}/liberer` | `Idempotency-Key` |


### Rules shared by the three services

1. **Idempotency.** Every write below reads the optional header `Idempotency-Key` (up to 100 characters).
   - Key never seen: apply the operation and store the key **in the same database transaction**.
   - Key already applied for the same operation: change nothing, answer `200` with the current state.
   - Key already applied for a different operation: `409 IDEMPOTENCY_KEY_REUSED`.
   - A refused request (4xx) does **not** store its key.
2. **Concurrency.** `@Version` on the entity. Two simultaneous writes never both use the same stock or money: the loser gets `409` (`CONCURRENT_MODIFICATION` or `DATA_INTEGRITY_VIOLATION`), and the orchestrator retries it.
3. **Errors.** Same JSON as the hotel service: `timestamp, status, error, code, message, path, details`. The orchestrator reads `code`, so spell the codes exactly.
4. **4xx means "nothing changed", 5xx means "unknown".** Never answer 5xx for a business refusal, and never 2xx for something not done.
5. **Correlation.** Read `X-Correlation-Id` (8 to 64 letters, digits or `-`; otherwise generate one), put it in every log line and return it.
6. **Health.** `GET /health/live` and `GET /health/ready`, without authentication.


---

## 4. Files to create (6)

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/exception/IdempotencyKeyReusedException.java`

```java
package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

public class IdempotencyKeyReusedException extends BusinessException {
    public IdempotencyKeyReusedException(String cle) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "La clé d'idempotence " + cle + " a déjà servi pour une autre opération");
    }
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/idempotence/Idempotence.java`

```java
package tn.enit.touroperateur.hotel.idempotence;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.hotel.exception.IdempotencyKeyReusedException;

/** Makes a write safe to retry. Must run in the same transaction as the write itself. */
@Component
public class Idempotence {

    private final RequeteTraiteeRepository repository;

    public Idempotence(RequeteTraiteeRepository repository) {
        this.repository = repository;
    }

    /** True when this key was already applied: the caller must then change nothing. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean dejaTraitee(String cle, String operation) {
        if (cle == null) {
            return false;
        }
        return repository.findById(cle).map(r -> {
            if (!r.getOperation().equals(operation)) {
                throw new IdempotencyKeyReusedException(cle);
            }
            return true;
        }).orElse(false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enregistrer(String cle, String operation) {
        if (cle != null) {
            repository.saveAndFlush(new RequeteTraitee(cle, operation));
        }
    }
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/idempotence/RequeteTraitee.java`

```java
package tn.enit.touroperateur.hotel.idempotence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/** One row per write already applied. The primary key is the caller's Idempotency-Key. */
@Entity
@Table(name = "requetes_traitees")
public class RequeteTraitee implements Persistable<String> {

    @Id
    @Column(length = 100)
    private String cle;

    @Column(nullable = false, length = 150)
    private String operation;

    @Column(name = "traitee_le", nullable = false)
    private Instant traiteeLe = Instant.now();

    protected RequeteTraitee() {
    }

    public RequeteTraitee(String cle, String operation) {
        this.cle = cle;
        this.operation = operation;
    }

    public String getOperation() {
        return operation;
    }

    @Override
    public String getId() {
        return cle;
    }

    /** Always INSERT, never merge: two requests with the same key must collide on the primary key. */
    @Override
    public boolean isNew() {
        return true;
    }
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/idempotence/RequeteTraiteeRepository.java`

```java
package tn.enit.touroperateur.hotel.idempotence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RequeteTraiteeRepository extends JpaRepository<RequeteTraitee, String> {
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/observabilite/CorrelationFilter.java`

```java
package tn.enit.touroperateur.hotel.observabilite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/** Puts the X-Correlation-Id of the request in every log line, and logs one line per request. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CorrelationFilter.class);
    private static final String HEADER = "X-Correlation-Id";
    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9-]{8,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String received = req.getHeader(HEADER);
        String id = received != null && FORMAT.matcher(received).matches() ? received : UUID.randomUUID().toString();
        MDC.put("correlationId", id);
        res.setHeader(HEADER, id);
        long start = System.nanoTime();
        try {
            chain.doFilter(req, res);
        } finally {
            log.info("{} {} -> {} en {} ms", req.getMethod(), req.getRequestURI(), res.getStatus(),
                    (System.nanoTime() - start) / 1_000_000);
            MDC.remove("correlationId");
        }
    }
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/observabilite/HealthController.java`

```java
package tn.enit.touroperateur.hotel.observabilite;

import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

    private final JdbcTemplate jdbc;

    public HealthController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Liveness: the process answers. */
    @GetMapping("/health/live")
    public Map<String, String> live() {
        return Map.of("status", "UP");
    }

    /** Readiness: the database answers too. */
    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, String>> ready() {
        try {
            jdbc.queryForObject("select 1", Integer.class);
            return ResponseEntity.ok(Map.of("status", "UP", "database", "UP"));
        } catch (RuntimeException e) {
            return ResponseEntity.status(503).body(Map.of("status", "DOWN", "database", "DOWN"));
        }
    }
}
```

---

## 5. Files to replace (5)

Full final content of each file.

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/controller/ChambreController.java`

```java
package tn.enit.touroperateur.hotel.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;
import tn.enit.touroperateur.hotel.service.ChambreService;

import java.net.URI;
import java.util.List;

/**
 * Web service endpoints H1 … H8 (base path {@value #BASE_PATH}).
 * {@code @Validated} turns on the checks on query parameters; {@code @Valid} checks the request bodies.
 */
@RestController
@RequestMapping(ChambreController.BASE_PATH)
@Validated
public class ChambreController {

    static final String BASE_PATH = "/api/v1/chambres";

    private final ChambreService service;

    public ChambreController(ChambreService service) {
        this.service = service;
    }

    /** H1: 201 Created + Location. */
    @PostMapping
    public ResponseEntity<ChambreResponse> create(@Valid @RequestBody ChambreRequest req) {
        ChambreResponse created = service.create(req);
        URI location = UriComponentsBuilder.fromPath(BASE_PATH + "/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    /** H2: every category, or only those with {@code capacite >= capaciteMin}. */
    @GetMapping
    public ResponseEntity<List<ChambreResponse>> getAll(
            @RequestParam(value = "capaciteMin", required = false) @PositiveOrZero Integer capaciteMin) {
        return ResponseEntity.ok(service.findAll(capaciteMin));
    }

    /** H3. */
    @GetMapping("/{id}")
    public ResponseEntity<ChambreResponse> getOne(@PathVariable("id") Long id) {
        return ResponseEntity.ok(service.findById(id));
    }

    /** H4. */
    @PutMapping("/{id}")
    public ResponseEntity<ChambreResponse> update(@PathVariable("id") Long id,
                                                  @Valid @RequestBody ChambreRequest req) {
        return ResponseEntity.ok(service.update(id, req));
    }

    /** H5: 204 No Content. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** H6: always 200 for a known id; "not enough" is answered with {@code disponible: false}. */
    @GetMapping("/{id}/disponibilite")
    public ResponseEntity<DisponibiliteResponse> disponibilite(
            @PathVariable("id") Long id,
            @RequestParam("chambres") @Positive int chambres,
            @RequestParam(value = "personnes", required = false) @Positive Integer personnes) {
        return ResponseEntity.ok(service.verifierDisponibilite(id, chambres, personnes));
    }

    /** H7. */
    @PostMapping("/{id}/reserver")
    public ResponseEntity<ChambreResponse> reserver(@PathVariable("id") Long id,
                                                    @Valid @RequestBody ReservationChambreRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.reserver(id, req, cle));
    }

    /** H8: undo of H7. */
    @PostMapping("/{id}/liberer")
    public ResponseEntity<ChambreResponse> liberer(@PathVariable("id") Long id,
                                                   @Valid @RequestBody LiberationChambreRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.liberer(id, req, cle));
    }
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/exception/GlobalExceptionHandler.java`

```java
package tn.enit.touroperateur.hotel.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Maps every exception of the hotel service to an {@link ErrorResponse}.
 * Business errors carry their own status and code; framework errors get the code of the catalogue (doc 03 §4).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final List<FieldErrorDetail> NO_DETAILS = List.of();

    // ---------- business rules (404, 409, 422) ----------

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException ex, HttpServletRequest req) {
        return build(ex.getStatus(), ex.getCode(), ex.getMessage(), req, NO_DETAILS);
    }

    // ---------- invalid input (400) ----------

    /** {@code @Valid} request body. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        List<FieldErrorDetail> details = sorted(ex.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::toDetail)
                .toList());
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Requête invalide", req, details);
    }

    /** Constraint on a query parameter of a {@code @Validated} controller. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraint(ConstraintViolationException ex, HttpServletRequest req) {
        List<FieldErrorDetail> details = sorted(toDetails(ex.getConstraintViolations()));
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Paramètre(s) invalide(s)", req, details);
    }

    /** Broken JSON or a value of the wrong type in the body. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleNotReadable(HttpMessageNotReadableException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST",
                "Corps de requête illisible ou mal formé", req, NO_DETAILS);
    }

    /** Path variable or query parameter that cannot be converted, e.g. {@code /chambres/abc}. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest req) {
        String message = String.format("Paramètre '%s' invalide: '%s'", ex.getName(), ex.getValue());
        return build(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", message, req, NO_DETAILS);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingParam(MissingServletRequestParameterException ex, HttpServletRequest req) {
        String message = String.format("Paramètre obligatoire manquant: '%s'", ex.getParameterName());
        return build(HttpStatus.BAD_REQUEST, "MISSING_PARAMETER", message, req, NO_DETAILS);
    }

    // ---------- conflicts in the database (409) ----------

    /** Stale {@code @Version}: the row was changed by another request in the meantime. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimisticLock(OptimisticLockingFailureException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                "La chambre a été modifiée par une autre requête, veuillez réessayer", req, NO_DETAILS);
    }

    /** Safety net, e.g. two creates of the same {@code type} at the same time. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "DATA_INTEGRITY_VIOLATION",
                "La requête viole une contrainte de données", req, NO_DETAILS);
    }

    // ---------- anything else (500) ----------

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleAny(Exception ex, HttpServletRequest req) {
        // Spring's own HTTP errors (404 unknown URL, 405, 415...) keep their status.
        if (ex instanceof org.springframework.web.ErrorResponse e) {
            HttpStatus status = HttpStatus.valueOf(e.getStatusCode().value());
            return build(status, status.name(), "Requête non prise en charge", req, NO_DETAILS);
        }
        log.error("Erreur inattendue sur {} {}", req.getMethod(), req.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "Erreur interne inattendue", req, NO_DETAILS);
    }

    private ResponseEntity<ErrorResponse> build(HttpStatus status, String code, String message,
                                                HttpServletRequest req, List<FieldErrorDetail> details) {
        ErrorResponse body = new ErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                code,
                message,
                req.getRequestURI(),
                details);
        return new ResponseEntity<>(body, status);
    }

    // ---------- details helpers ----------

    private static FieldErrorDetail toDetail(FieldError error) {
        return new FieldErrorDetail(error.getField(), error.getDefaultMessage());
    }

    private static List<FieldErrorDetail> toDetails(Collection<ConstraintViolation<?>> violations) {
        return violations.stream()
                .map(v -> new FieldErrorDetail(parameterName(v), v.getMessage()))
                .toList();
    }

    /** The property path of a parameter is "method.parameter" (e.g. "disponibilite.chambres"): keep the parameter. */
    private static String parameterName(ConstraintViolation<?> violation) {
        String path = violation.getPropertyPath().toString();
        return path.substring(path.lastIndexOf('.') + 1);
    }

    /** Stable order, so clients and tests see the same list every time. */
    private static List<FieldErrorDetail> sorted(List<FieldErrorDetail> details) {
        return details.stream()
                .sorted(Comparator.comparing(FieldErrorDetail::field).thenComparing(FieldErrorDetail::message))
                .toList();
    }
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/service/ChambreService.java`

```java
package tn.enit.touroperateur.hotel.service;

import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;

import java.util.List;

/** Use cases of the hotel service (UC-H1 … UC-H8). */
public interface ChambreService {

    /** UC-H1: creates a room category. */
    ChambreResponse create(ChambreRequest req);

    /** UC-H2: every category, or only those holding at least {@code capaciteMin} people. */
    List<ChambreResponse> findAll(Integer capaciteMin);

    /** UC-H3: one category. */
    ChambreResponse findById(Long id);

    /** UC-H4: replaces every field of a category. */
    ChambreResponse update(Long id, ChambreRequest req);

    /** UC-H5: deletes a category. */
    void delete(Long id);

    /** UC-H6: can {@code nombreChambres} rooms be booked (for {@code nombrePersonnes} people)? Changes nothing. */
    DisponibiliteResponse verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes);

    /** UC-H7: takes rooms out of the stock. */
    ChambreResponse reserver(Long id, ReservationChambreRequest req, String cle);

    /** UC-H8: puts rooms back into the stock. */
    ChambreResponse liberer(Long id, LiberationChambreRequest req, String cle);
}
```

### `hotel-service-v2/src/main/java/tn/enit/touroperateur/hotel/service/impl/ChambreServiceImpl.java`

```java
package tn.enit.touroperateur.hotel.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.exception.ChambreNotFoundException;
import tn.enit.touroperateur.hotel.idempotence.Idempotence;
import tn.enit.touroperateur.hotel.mapper.ChambreMapper;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;
import tn.enit.touroperateur.hotel.service.ChambreService;
import tn.enit.touroperateur.hotel.validation.ChambreValidator;

import java.math.BigDecimal;
import java.util.List;

@Service
public class ChambreServiceImpl implements ChambreService {

    private final ChambreRepository repository;
    private final ChambreMapper mapper;
    private final ChambreValidator validator;
    private final Idempotence idempotence;

    public ChambreServiceImpl(ChambreRepository repository, ChambreMapper mapper, ChambreValidator validator,
                              Idempotence idempotence) {
        this.repository = repository;
        this.mapper = mapper;
        this.validator = validator;
        this.idempotence = idempotence;
    }

    @Override
    @Transactional
    public ChambreResponse create(ChambreRequest req) {
        validator.assertTypeUnique(req.type());
        Chambre chambre = mapper.toEntity(req);
        return mapper.toResponse(repository.save(chambre));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChambreResponse> findAll(Integer capaciteMin) {
        List<Chambre> chambres;
        if (capaciteMin == null) {
            chambres = repository.findAll();
        } else {
            chambres = repository.findByCapaciteGreaterThanEqual(capaciteMin);
        }
        return chambres.stream().map(mapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ChambreResponse findById(Long id) {
        return mapper.toResponse(findChambre(id));
    }

    @Override
    @Transactional
    public ChambreResponse update(Long id, ChambreRequest req) {
        Chambre chambre = findChambre(id);
        validator.assertTypeUniqueForUpdate(id, req.type());
        mapper.updateEntity(chambre, req);
        return mapper.toResponse(repository.save(chambre));
    }

    @Override
    @Transactional
    public void delete(Long id) {
        Chambre chambre = findChambre(id);
        repository.delete(chambre);
    }

    @Override
    @Transactional(readOnly = true)
    public DisponibiliteResponse verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes) {
        Chambre chambre = findChambre(id);

        boolean assezDeChambres = chambre.getNombreDisponible() >= nombreChambres;
        boolean assezDePlaces = nombrePersonnes == null
                || chambre.getCapacite() * nombreChambres >= nombrePersonnes;
        BigDecimal prixTotal = chambre.getPrix().multiply(BigDecimal.valueOf(nombreChambres));

        return new DisponibiliteResponse(
                chambre.getId(),
                chambre.getType(),
                nombreChambres,
                chambre.getNombreDisponible(),
                assezDeChambres,
                assezDePlaces,
                prixTotal);
    }

    @Override
    @Transactional
    public ChambreResponse reserver(Long id, ReservationChambreRequest req, String cle) {
        int nombreChambres = req.nombreChambres();
        String operation = "reserver:" + id + ":" + nombreChambres;
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Chambre chambre = findChambre(id);
        if (dejaTraitee) {
            return mapper.toResponse(chambre);
        }

        // order fixed by doc 03: 404 (above) → 422 stock → 422 capacity
        validator.assertDisponibilite(chambre, nombreChambres);
        validator.assertCapacite(chambre, nombreChambres, req.nombrePersonnes());

        chambre.retirerChambres(nombreChambres);
        idempotence.enregistrer(cle, operation);
        return mapper.toResponse(repository.saveAndFlush(chambre));
    }

    @Override
    @Transactional
    public ChambreResponse liberer(Long id, LiberationChambreRequest req, String cle) {
        String operation = "liberer:" + id + ":" + req.nombreChambres();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Chambre chambre = findChambre(id);
        if (dejaTraitee) {
            return mapper.toResponse(chambre);
        }
        chambre.ajouterChambres(req.nombreChambres());
        idempotence.enregistrer(cle, operation);
        return mapper.toResponse(repository.saveAndFlush(chambre));
    }

    /** The only place that loads a {@link Chambre}: an unknown id always ends in a 404. */
    private Chambre findChambre(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ChambreNotFoundException(id));
    }
}
```

### `hotel-service-v2/src/main/resources/application.yml`

```yaml
server:
  port: 8082
logging.pattern.correlation: "[%X{correlationId:-}] "
spring:
  application.name: hotel-service
  datasource.url: jdbc:h2:mem:hoteldb
  jpa.hibernate.ddl-auto: update
  jpa.defer-datasource-initialization: true
  h2.console.enabled: true
  mvc.problemdetails.enabled: false
```

---

## 6. Acceptance test

Starts the real service on a free port with an in-memory database and calls it over HTTP. It includes simultaneous requests.

### `hotel-service-v2/src/test/java/tn/enit/touroperateur/hotel/ContratHotelTest.java`

```java
package tn.enit.touroperateur.hotel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Contract between hotel and the tour orchestrator. Do not change this file: change the service until it passes. */
class ContratHotelTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext app;
    private static String base;

    private record Rep(int status, JsonNode body, HttpResponse<String> raw) {
        String code() { return body.path("code").asText(); }
    }

    @BeforeAll
    static void start() {
        app = SpringApplication.run(HotelServiceApplication.class, "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:contrat;DB_CLOSE_DELAY=-1");
        base = "http://localhost:" + app.getEnvironment().getProperty("local.server.port");
    }

    @AfterAll
    static void stop() {
        app.close();
    }

    private static Rep call(String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            b.headers(headers);
        }
        HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Rep(r.statusCode(), JSON.readTree(r.body().isEmpty() ? "{}" : r.body()), r);
    }

    private static String[] key(String k) {
        return new String[]{"Idempotency-Key", k};
    }

    private static void expectError(Rep r, int status, String code) {
        assertEquals(status, r.status(), r.body().toString());
        assertEquals(code, r.code(), r.body().toString());
        for (String field : List.of("timestamp", "status", "error", "code", "message", "path", "details")) {
            assertTrue(r.body().has(field), "missing field " + field);
        }
    }

    /** Sends the same call n times at once and returns the status codes. */
    private static List<Integer> together(int n, java.util.function.IntFunction<String[]> headers,
                                          String path, String body) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<Rep>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                String[] h = headers.apply(i);
                futures.add(pool.submit(() -> call("POST", path, body, h)));
            }
            List<Integer> codes = new ArrayList<>();
            for (Future<Rep> f : futures) {
                codes.add(f.get().status());
            }
            return codes;
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void healthAndCorrelation() throws Exception {
        assertEquals("UP", call("GET", "/health/live", null).body().path("status").asText());
        assertEquals("UP", call("GET", "/health/ready", null).body().path("status").asText());
        Rep r = call("GET", "/health/live", null, "X-Correlation-Id", "contrat-12345");
        assertEquals("contrat-12345", r.raw().headers().firstValue("X-Correlation-Id").orElse(""));
        String replaced = call("GET", "/health/live", null, "X-Correlation-Id", "bad id!")
                .raw().headers().firstValue("X-Correlation-Id").orElse("");
        assertTrue(replaced.length() >= 8 && !replaced.contains(" "), "an invalid id must be replaced");
    }

    @Test
    void unknownUrlIs404AndWrongMethodIs405() throws Exception {
        assertEquals(404, call("GET", "/api/v1/nothing-here", null).status());
        assertEquals(405, call("DELETE", "/api/v1/chambres", null).status());
    }

    private static final java.util.concurrent.atomic.AtomicInteger SEQ = new java.util.concurrent.atomic.AtomicInteger();

    private static String create(int rooms) throws Exception {
        String type = "TEST_" + (char) ('A' + SEQ.getAndIncrement());
        Rep r = call("POST", "/api/v1/chambres", "{\"type\":\"" + type + "\",\"capacite\":2,\"nombreDisponible\":"
                + rooms + ",\"prix\":100}");
        assertEquals(201, r.status(), r.body().toString());
        return "/api/v1/chambres/" + r.body().path("id").asLong();
    }

    private static int rooms(String chambre) throws Exception {
        return call("GET", chambre, null).body().path("nombreDisponible").asInt();
    }

    @Test
    void sameKeyIsAppliedOnce() throws Exception {
        String chambre = create(5);
        String k = UUID.randomUUID().toString();
        String body = "{\"nombreChambres\":2,\"nombrePersonnes\":4}";
        assertEquals(200, call("POST", chambre + "/reserver", body, key(k)).status());
        assertEquals(200, call("POST", chambre + "/reserver", body, key(k)).status());
        assertEquals(3, rooms(chambre));
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":1}", key(k)), 409, "IDEMPOTENCY_KEY_REUSED");
        String k2 = UUID.randomUUID().toString();
        call("POST", chambre + "/liberer", "{\"nombreChambres\":2}", key(k2));
        call("POST", chambre + "/liberer", "{\"nombreChambres\":2}", key(k2));
        assertEquals(5, rooms(chambre));
    }

    @Test
    void refusedRequestDoesNotUseTheKey() throws Exception {
        String chambre = create(1);
        String k = UUID.randomUUID().toString();
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":2}", key(k)), 422, "CHAMBRES_INDISPONIBLES");
        call("POST", chambre + "/liberer", "{\"nombreChambres\":1}");
        assertEquals(200, call("POST", chambre + "/reserver", "{\"nombreChambres\":2}", key(k)).status());
        assertEquals(0, rooms(chambre));
    }

    @Test
    void simultaneousBookingsNeverOversell() throws Exception {
        String chambre = create(3);
        List<Integer> codes = together(12, i -> key(UUID.randomUUID().toString()), chambre + "/reserver", "{\"nombreChambres\":1}");
        long ok = codes.stream().filter(c -> c == 200).count();
        assertTrue(codes.stream().allMatch(c -> c == 200 || c == 409 || c == 422), "codes " + codes);
        assertEquals(3 - (int) ok, rooms(chambre));
        String other = create(10);
        String k = UUID.randomUUID().toString();
        List<Integer> same = together(6, i -> key(k), other + "/reserver", "{\"nombreChambres\":1}");
        assertTrue(same.stream().allMatch(c -> c == 200 || c == 409), "codes " + same);
        assertEquals(9, rooms(other));
    }

    @Test
    void existingBehaviourIsUnchanged() throws Exception {
        String chambre = create(5);
        assertEquals(200, call("POST", chambre + "/reserver", "{\"nombreChambres\":2}").status());
        assertEquals(200, call("POST", chambre + "/liberer", "{\"nombreChambres\":2}").status());
        assertEquals(5, rooms(chambre));
        expectError(call("GET", "/api/v1/chambres/99999", null), 404, "CHAMBRE_NOT_FOUND");
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":1,\"nombrePersonnes\":3}"), 422, "CAPACITE_INSUFFISANTE");
        expectError(call("POST", chambre + "/reserver", "{\"nombreChambres\":0}"), 400, "VALIDATION_ERROR");
    }
}
```

---

## 7. Done when

- [ ] `mvn test` is green in `hotel-service-v2/`, including `ContratHotelTest` and the tests that already existed
- [ ] `git diff --stat main` lists only files under `hotel-service-v2/`
- [ ] The service starts with `mvn spring-boot:run` and `GET /health/ready` answers `{"status":"UP",...}`
- [ ] The branch is pushed and a pull request to `main` is open
