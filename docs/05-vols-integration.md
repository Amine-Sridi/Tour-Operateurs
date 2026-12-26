# Microservice **Vols** — Integration with the tour orchestrator

> **Owner:** Yahya Houimdi · **Branch:** `integration/vols` · **Folder:** `vols-microservice/` only
> **Goal:** make the service safe to call from the booking saga in `tour-service`. The code in sections 4 and 5 was compiled and run against `main` (commit `afc68d5`) and passes the test in section 6.

---

## 1. How to work on this file

- Start from an up-to-date `main`: `git checkout main && git pull && git checkout -b integration/vols`.
- Change files **only inside `vols-microservice/`**. Nobody else edits that folder, so the merge has no conflict.
- Do not rename a path, a JSON field, an error `code` or a header: the orchestrator depends on them.
- Create the files of section 4, replace those of section 5, add the test of section 6, then run `mvn test`.
- If a file of section 5 has changed since commit `afc68d5`, keep your newer changes and apply only the differences.
- If a test fails, fix the service, not the test.

## 2. Why these changes

The saga books seats, and gives them back when a later step fails. On today's `main`:

| Situation | Today | Needed |
|---|---|---|
| `POST /vols/TU712/reserver`, `/liberer`, `GET /disponibilite` | 404, endpoints missing | implemented |
| Unknown flight | 500 | 404 `VOL_NOT_FOUND` |
| Duplicate `numero` | 500 | 409 `VOL_ALREADY_EXISTS` |
| Same request sent twice after a network timeout | not possible yet | applied once |

## 3. Contract

Base URL `http://localhost:8083/api/v1`. The five CRUD endpoints keep their paths and bodies.

| Method | Path | Body / query | Success | Refusals |
|---|---|---|---|---|
| `GET` | `/vols/{numero}/disponibilite` | `?sieges=n` | `200` `{numero, nombreDemande, nombreDisponible, disponible, prixTotal}` | 400, 404 |
| `POST` | `/vols/{numero}/reserver` | `{"nombreSieges": n}` | `200` `VolResponse` | 400, 404, 409, 422 `SIEGES_INSUFFISANTS` |
| `POST` | `/vols/{numero}/liberer` | `{"nombreSieges": n}` | `200` `VolResponse` | 400, 404, 409 |

`disponibilite` always answers `200` for a known flight, with `disponible: false` when seats are missing.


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

## 4. Files to create (15)

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/dto/DisponibiliteVolResponse.java`

```java
package tn.enit.touroperateur.vols.dto;

import java.math.BigDecimal;

public record DisponibiliteVolResponse(String numero, int nombreDemande, int nombreDisponible,
                                       boolean disponible, BigDecimal prixTotal) {}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/dto/SiegesRequest.java`

```java
package tn.enit.touroperateur.vols.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Body of reserver and liberer. */
public record SiegesRequest(@NotNull @Positive Integer nombreSieges) {}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/BusinessException.java`

```java
package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

/**
 * A request that is well formed but refused by a business rule.
 * Each subclass fixes its HTTP status and its {@code code}, which the orchestrator reads.
 */
public abstract class BusinessException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected BusinessException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/ErrorResponse.java`

```java
package tn.enit.touroperateur.vols.exception;

import java.time.Instant;
import java.util.List;

/**
 * Body of every error of the hotel service (contract shared with the orchestrator).
 *
 * @param error   HTTP reason phrase, e.g. "Unprocessable Entity"
 * @param code    machine-readable error code, e.g. "CHAMBRES_INDISPONIBLES"
 * @param path    request URI
 * @param details one entry per invalid field for VALIDATION_ERROR, empty otherwise
 */
public record ErrorResponse(Instant timestamp,
                            int status,
                            String error,
                            String code,
                            String message,
                            String path,
                            List<FieldErrorDetail> details) {
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/FieldErrorDetail.java`

```java
package tn.enit.touroperateur.vols.exception;

/** One invalid field or parameter of a VALIDATION_ERROR. */
public record FieldErrorDetail(String field, String message) {
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/GlobalExceptionHandler.java`

```java
package tn.enit.touroperateur.vols.exception;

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
 * Maps every exception of the vols service to an {@link ErrorResponse}.
 * Business errors carry their own status and code; framework errors get the code of the catalogue.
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

    /** Path variable or query parameter that cannot be converted, e.g. {@code a text value for a number}. */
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
                "Le vol a été modifié par une autre requête, veuillez réessayer", req, NO_DETAILS);
    }

    /** Safety net, e.g. two creates of the same number at the same time. */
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

    /** The property path of a parameter is "method.parameter" (e.g. "method.param"): keep the parameter. */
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

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/IdempotencyKeyReusedException.java`

```java
package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

public class IdempotencyKeyReusedException extends BusinessException {
    public IdempotencyKeyReusedException(String cle) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "La clé d'idempotence " + cle + " a déjà servi pour une autre opération");
    }
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/SiegesInsuffisantsException.java`

```java
package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

public class SiegesInsuffisantsException extends BusinessException {
    public SiegesInsuffisantsException(String numero, int demandes, int disponibles) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "SIEGES_INSUFFISANTS",
                "Vol " + numero + ": " + demandes + " sièges demandés, " + disponibles + " disponibles");
    }
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/VolAlreadyExistsException.java`

```java
package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

public class VolAlreadyExistsException extends BusinessException {
    public VolAlreadyExistsException(String numero) {
        super(HttpStatus.CONFLICT, "VOL_ALREADY_EXISTS",
                "Le vol " + numero + " existe déjà");
    }
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/exception/VolNotFoundException.java`

```java
package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

public class VolNotFoundException extends BusinessException {
    public VolNotFoundException(String numero) {
        super(HttpStatus.NOT_FOUND, "VOL_NOT_FOUND",
                "Vol " + numero + " introuvable");
    }
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/idempotence/Idempotence.java`

```java
package tn.enit.touroperateur.vols.idempotence;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.vols.exception.IdempotencyKeyReusedException;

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

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/idempotence/RequeteTraitee.java`

```java
package tn.enit.touroperateur.vols.idempotence;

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

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/idempotence/RequeteTraiteeRepository.java`

```java
package tn.enit.touroperateur.vols.idempotence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RequeteTraiteeRepository extends JpaRepository<RequeteTraitee, String> {
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/observabilite/CorrelationFilter.java`

```java
package tn.enit.touroperateur.vols.observabilite;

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

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/observabilite/HealthController.java`

```java
package tn.enit.touroperateur.vols.observabilite;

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

## 5. Files to replace (9)

Full final content of each file.

### `vols-microservice/pom.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.3.5</version>
        <relativePath/>
    </parent>

    <groupId>tn.enit.touroperateur</groupId>
    <artifactId>vols</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <name>vols-service</name>

    <properties>
        <java.version>17</java.version>
    </properties>

    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-jpa</artifactId>
        </dependency>
        <dependency>
            <groupId>com.h2database</groupId>
            <artifactId>h2</artifactId>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>org.springdoc</groupId>
            <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
            <version>2.6.0</version>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/controller/VolController.java`

```java
package tn.enit.touroperateur.vols.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import tn.enit.touroperateur.vols.dto.CreateVolRequest;
import tn.enit.touroperateur.vols.dto.DisponibiliteVolResponse;
import tn.enit.touroperateur.vols.dto.SiegesRequest;
import tn.enit.touroperateur.vols.dto.UpdateVolRequest;
import tn.enit.touroperateur.vols.dto.VolResponse;
import tn.enit.touroperateur.vols.service.VolService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/vols")
@Validated
public class VolController {

    private final VolService service;

    public VolController(VolService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<VolResponse> create(@Valid @RequestBody CreateVolRequest req) {
        VolResponse created = service.create(req);
        return ResponseEntity.created(URI.create("/api/v1/vols/" + created.numero())).body(created);
    }

    @GetMapping
    public ResponseEntity<List<VolResponse>> getAll(@RequestParam(required = false) @PositiveOrZero Integer siegesMin) {
        return ResponseEntity.ok(service.findAll(siegesMin));
    }

    @GetMapping("/{numero}")
    public ResponseEntity<VolResponse> getOne(@PathVariable String numero) {
        return ResponseEntity.ok(service.findByNumero(numero));
    }

    @PutMapping("/{numero}")
    public ResponseEntity<VolResponse> update(@PathVariable String numero, @Valid @RequestBody UpdateVolRequest req) {
        return ResponseEntity.ok(service.update(numero, req));
    }

    @DeleteMapping("/{numero}")
    public ResponseEntity<Void> delete(@PathVariable String numero) {
        service.delete(numero);
        return ResponseEntity.noContent().build();
    }

    /** Always 200 for a known flight: "not enough" is answered with {@code disponible: false}. */
    @GetMapping("/{numero}/disponibilite")
    public ResponseEntity<DisponibiliteVolResponse> disponibilite(@PathVariable String numero,
                                                                  @RequestParam @Positive int sieges) {
        return ResponseEntity.ok(service.verifierDisponibilite(numero, sieges));
    }

    @PostMapping("/{numero}/reserver")
    public ResponseEntity<VolResponse> reserver(@PathVariable String numero, @Valid @RequestBody SiegesRequest req,
                                                @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.reserver(numero, req, cle));
    }

    /** Undo of reserver. */
    @PostMapping("/{numero}/liberer")
    public ResponseEntity<VolResponse> liberer(@PathVariable String numero, @Valid @RequestBody SiegesRequest req,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.liberer(numero, req, cle));
    }
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/dto/CreateVolRequest.java`

```java
package tn.enit.touroperateur.vols.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record CreateVolRequest(
        @NotNull @Pattern(regexp = "^[A-Z0-9]{3,10}$") String numero,
        @NotNull @PositiveOrZero Integer nombreSiegesDisponibles,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal prix) {}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/dto/UpdateVolRequest.java`

```java
package tn.enit.touroperateur.vols.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

// numero is immutable; a missing field keeps its current value
public record UpdateVolRequest(
        @PositiveOrZero Integer nombreSiegesDisponibles,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal prix) {}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/entity/Vol.java`

```java
package tn.enit.touroperateur.vols.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "vols")
public class Vol {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 10)
    private String numero;

    @Column(name = "nombre_sieges_disponibles", nullable = false)
    private int nombreSiegesDisponibles;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal prix;

    /** Optimistic locking: two simultaneous bookings cannot both use the last seat. */
    @Version
    private Long version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getNumero() { return numero; }
    public void setNumero(String numero) { this.numero = numero; }
    public int getNombreSiegesDisponibles() { return nombreSiegesDisponibles; }
    public void setNombreSiegesDisponibles(int n) { this.nombreSiegesDisponibles = n; }
    public BigDecimal getPrix() { return prix; }
    public void setPrix(BigDecimal prix) { this.prix = prix; }
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/repository/VolRepository.java`

```java
package tn.enit.touroperateur.vols.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.vols.entity.Vol;

import java.util.List;
import java.util.Optional;

public interface VolRepository extends JpaRepository<Vol, Long> {
    Optional<Vol> findByNumero(String numero);
    boolean existsByNumero(String numero);
    List<Vol> findByNombreSiegesDisponiblesGreaterThanEqual(int sieges);
}
```

### `vols-microservice/src/main/java/tn/enit/touroperateur/vols/service/VolService.java`

```java
package tn.enit.touroperateur.vols.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.vols.dto.CreateVolRequest;
import tn.enit.touroperateur.vols.dto.DisponibiliteVolResponse;
import tn.enit.touroperateur.vols.dto.SiegesRequest;
import tn.enit.touroperateur.vols.dto.UpdateVolRequest;
import tn.enit.touroperateur.vols.dto.VolResponse;
import tn.enit.touroperateur.vols.entity.Vol;
import tn.enit.touroperateur.vols.exception.SiegesInsuffisantsException;
import tn.enit.touroperateur.vols.exception.VolAlreadyExistsException;
import tn.enit.touroperateur.vols.exception.VolNotFoundException;
import tn.enit.touroperateur.vols.idempotence.Idempotence;
import tn.enit.touroperateur.vols.repository.VolRepository;

import java.math.BigDecimal;
import java.util.List;

@Service
public class VolService {

    private final VolRepository repository;
    private final Idempotence idempotence;

    public VolService(VolRepository repository, Idempotence idempotence) {
        this.repository = repository;
        this.idempotence = idempotence;
    }

    @Transactional
    public VolResponse create(CreateVolRequest req) {
        if (repository.existsByNumero(req.numero())) {
            throw new VolAlreadyExistsException(req.numero());
        }
        Vol vol = new Vol();
        vol.setNumero(req.numero());
        vol.setNombreSiegesDisponibles(req.nombreSiegesDisponibles());
        vol.setPrix(req.prix());
        return VolResponse.from(repository.save(vol));
    }

    @Transactional(readOnly = true)
    public List<VolResponse> findAll(Integer siegesMin) {
        List<Vol> vols = (siegesMin == null)
                ? repository.findAll()
                : repository.findByNombreSiegesDisponiblesGreaterThanEqual(siegesMin);
        return vols.stream().map(VolResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public VolResponse findByNumero(String numero) {
        return VolResponse.from(findVol(numero));
    }

    @Transactional
    public VolResponse update(String numero, UpdateVolRequest req) {
        Vol vol = findVol(numero);
        if (req.nombreSiegesDisponibles() != null) vol.setNombreSiegesDisponibles(req.nombreSiegesDisponibles());
        if (req.prix() != null) vol.setPrix(req.prix());
        return VolResponse.from(repository.save(vol));
    }

    @Transactional
    public void delete(String numero) {
        repository.delete(findVol(numero));
    }

    @Transactional(readOnly = true)
    public DisponibiliteVolResponse verifierDisponibilite(String numero, int nombreSieges) {
        Vol vol = findVol(numero);
        return new DisponibiliteVolResponse(vol.getNumero(), nombreSieges, vol.getNombreSiegesDisponibles(),
                vol.getNombreSiegesDisponibles() >= nombreSieges,
                vol.getPrix().multiply(BigDecimal.valueOf(nombreSieges)));
    }

    @Transactional
    public VolResponse reserver(String numero, SiegesRequest req, String cle) {
        String operation = "reserver:" + numero + ":" + req.nombreSieges();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Vol vol = findVol(numero);
        if (dejaTraitee) {
            return VolResponse.from(vol);
        }
        int disponibles = vol.getNombreSiegesDisponibles();
        if (req.nombreSieges() > disponibles) {
            throw new SiegesInsuffisantsException(numero, req.nombreSieges(), disponibles);
        }
        vol.setNombreSiegesDisponibles(disponibles - req.nombreSieges());
        idempotence.enregistrer(cle, operation);
        return VolResponse.from(repository.saveAndFlush(vol));
    }

    @Transactional
    public VolResponse liberer(String numero, SiegesRequest req, String cle) {
        String operation = "liberer:" + numero + ":" + req.nombreSieges();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Vol vol = findVol(numero);
        if (dejaTraitee) {
            return VolResponse.from(vol);
        }
        vol.setNombreSiegesDisponibles(vol.getNombreSiegesDisponibles() + req.nombreSieges());
        idempotence.enregistrer(cle, operation);
        return VolResponse.from(repository.saveAndFlush(vol));
    }

    private Vol findVol(String numero) {
        return repository.findByNumero(numero).orElseThrow(() -> new VolNotFoundException(numero));
    }
}
```

### `vols-microservice/src/main/resources/application.yml`

```yaml
server:
  port: 8083
logging.pattern.correlation: "[%X{correlationId:-}] "
spring:
  mvc:
    problemdetails:
      enabled: false
  application:
    name: vols-service
  datasource:
    url: jdbc:h2:mem:volsdb
  jpa:
    hibernate:
      ddl-auto: update
    defer-datasource-initialization: true
  h2:
    console:
      enabled: true
```

### `vols-microservice/src/main/resources/data.sql`

```sql
INSERT INTO vols (numero, nombre_sieges_disponibles, prix, version) VALUES
 ('TU712',  150, 320.00, 0),
 ('TU214',   80, 210.00, 0),
 ('AF1145',   5, 450.00, 0);
```

---

## 6. Acceptance test

Starts the real service on a free port with an in-memory database and calls it over HTTP. It includes simultaneous requests.

### `vols-microservice/src/test/java/tn/enit/touroperateur/vols/ContratVolsTest.java`

```java
package tn.enit.touroperateur.vols;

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

/** Contract between vols and the tour orchestrator. Do not change this file: change the service until it passes. */
class ContratVolsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext app;
    private static String base;

    private record Rep(int status, JsonNode body, HttpResponse<String> raw) {
        String code() { return body.path("code").asText(); }
    }

    @BeforeAll
    static void start() {
        app = SpringApplication.run(VolsApplication.class, "--server.port=0",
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
        assertEquals(405, call("DELETE", "/api/v1/vols", null).status());
    }

    private static String create(int seats) throws Exception {
        String numero = "T" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Rep r = call("POST", "/api/v1/vols",
                "{\"numero\":\"" + numero + "\",\"nombreSiegesDisponibles\":" + seats + ",\"prix\":100.50}");
        assertEquals(201, r.status(), r.body().toString());
        return "/api/v1/vols/" + numero;
    }

    private static int seats(String vol) throws Exception {
        return call("GET", vol, null).body().path("nombreSiegesDisponibles").asInt();
    }

    @Test
    void availability() throws Exception {
        String vol = create(5);
        JsonNode yes = call("GET", vol + "/disponibilite?sieges=3", null).body();
        assertTrue(yes.path("disponible").asBoolean());
        assertEquals(3, yes.path("nombreDemande").asInt());
        assertEquals(5, yes.path("nombreDisponible").asInt());
        assertEquals(0, yes.path("prixTotal").decimalValue().compareTo(new java.math.BigDecimal("301.50")));
        Rep no = call("GET", vol + "/disponibilite?sieges=6", null);
        assertEquals(200, no.status());
        assertEquals("false", no.body().path("disponible").asText());
    }

    @Test
    void reserveThenRelease() throws Exception {
        String vol = create(5);
        Rep r = call("POST", vol + "/reserver", "{\"nombreSieges\":2}");
        assertEquals(200, r.status());
        assertEquals(3, r.body().path("nombreSiegesDisponibles").asInt());
        assertEquals(200, call("POST", vol + "/liberer", "{\"nombreSieges\":2}").status());
        assertEquals(5, seats(vol));
    }

    @Test
    void sameKeyIsAppliedOnce() throws Exception {
        String vol = create(5);
        String k = UUID.randomUUID().toString();
        assertEquals(200, call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)).status());
        assertEquals(200, call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)).status());
        assertEquals(3, seats(vol));
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":1}", key(k)), 409, "IDEMPOTENCY_KEY_REUSED");
        String k2 = UUID.randomUUID().toString();
        call("POST", vol + "/liberer", "{\"nombreSieges\":2}", key(k2));
        call("POST", vol + "/liberer", "{\"nombreSieges\":2}", key(k2));
        assertEquals(5, seats(vol));
    }

    @Test
    void refusedRequestDoesNotUseTheKey() throws Exception {
        String vol = create(1);
        String k = UUID.randomUUID().toString();
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)), 422, "SIEGES_INSUFFISANTS");
        assertEquals(1, seats(vol));
        call("POST", vol + "/liberer", "{\"nombreSieges\":1}");
        assertEquals(200, call("POST", vol + "/reserver", "{\"nombreSieges\":2}", key(k)).status());
        assertEquals(0, seats(vol));
    }

    @Test
    void simultaneousBookingsNeverOversell() throws Exception {
        String vol = create(3);
        List<Integer> codes = together(12, i -> key(UUID.randomUUID().toString()), vol + "/reserver", "{\"nombreSieges\":1}");
        long ok = codes.stream().filter(c -> c == 200).count();
        assertTrue(codes.stream().allMatch(c -> c == 200 || c == 409 || c == 422), "codes " + codes);
        assertEquals(3 - (int) ok, seats(vol));
        String k = UUID.randomUUID().toString();
        String other = create(10);
        List<Integer> same = together(6, i -> key(k), other + "/reserver", "{\"nombreSieges\":1}");
        assertTrue(same.stream().allMatch(c -> c == 200 || c == 409), "codes " + same);
        assertEquals(9, seats(other));
    }

    @Test
    void errors() throws Exception {
        expectError(call("GET", "/api/v1/vols/XX999", null), 404, "VOL_NOT_FOUND");
        expectError(call("GET", "/api/v1/vols/XX999/disponibilite?sieges=1", null), 404, "VOL_NOT_FOUND");
        expectError(call("POST", "/api/v1/vols/XX999/reserver", "{\"nombreSieges\":1}"), 404, "VOL_NOT_FOUND");
        expectError(call("DELETE", "/api/v1/vols/XX999", null), 404, "VOL_NOT_FOUND");
        String vol = create(1);
        expectError(call("POST", "/api/v1/vols", "{\"numero\":\"" + vol.substring(vol.lastIndexOf('/') + 1)
                + "\",\"nombreSiegesDisponibles\":1,\"prix\":1}"), 409, "VOL_ALREADY_EXISTS");
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":0}"), 400, "VALIDATION_ERROR");
        expectError(call("POST", vol + "/reserver", "{\"nombreSieges\":"), 400, "MALFORMED_REQUEST");
        expectError(call("GET", vol + "/disponibilite?sieges=0", null), 400, "VALIDATION_ERROR");
        expectError(call("GET", vol + "/disponibilite", null), 400, "MISSING_PARAMETER");
        expectError(call("GET", vol + "/disponibilite?sieges=abc", null), 400, "INVALID_PARAMETER");
    }

    @Test
    void crudStillWorks() throws Exception {
        String vol = create(4);
        assertEquals(200, call("PUT", vol, "{\"nombreSiegesDisponibles\":9,\"prix\":80}").status());
        assertEquals(9, seats(vol));
        assertTrue(call("GET", "/api/v1/vols?siegesMin=100", null).body().size() >= 1, "TU712 has 150 seats");
        assertEquals(204, call("DELETE", vol, null).status());
        assertEquals(404, call("GET", vol, null).status());
    }
}
```

---

## 7. Done when

- [ ] `mvn test` is green in `vols-microservice/`, including `ContratVolsTest` and the tests that already existed
- [ ] `git diff --stat main` lists only files under `vols-microservice/`
- [ ] The service starts with `mvn spring-boot:run` and `GET /health/ready` answers `{"status":"UP",...}`
- [ ] The branch is pushed and a pull request to `main` is open
