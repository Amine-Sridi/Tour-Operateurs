# Microservice **Paiement** — Integration with the tour orchestrator

> **Owner:** Ahmed Ben Chaaben · **Branch:** `integration/paiement` · **Folder:** `paiement-service/` only
> **Goal:** make the service safe to call from the booking saga in `tour-service`. The code in sections 4 and 5 was compiled and run against `main` (commit `afc68d5`) and passes the test in section 6.

---

## 1. How to work on this file

- Start from an up-to-date `main`: `git checkout main && git pull && git checkout -b integration/paiement`.
- Change files **only inside `paiement-service/`**. Nobody else edits that folder, so the merge has no conflict.
- Do not rename a path, a JSON field, an error `code` or a header: the orchestrator depends on them.
- Create the files of section 4, replace those of section 5, add the test of section 6, then run `mvn test`.
- If a file of section 5 has changed since commit `afc68d5`, keep your newer changes and apply only the differences.
- If a test fails, fix the service, not the test.

## 2. Why these changes

The saga debits the account last, and refunds it when a booking is cancelled. On today's `main`:

| Situation | Today | Needed |
|---|---|---|
| Debit of 5000 on `CPT-0002` (300) | 200, balance **-4700** | 422 `SOLDE_INSUFFISANT`, balance unchanged |
| Unknown account | 500 | 404 `COMPTE_NOT_FOUND` |
| Port | `application.yml` says 8085, README says 8081 | **8081** |
| Same debit sent twice after a network timeout | debited twice | debited once |

The balance check must happen inside the debit itself. `solde-suffisant` alone is not enough: the balance can change between the check and the debit.

## 3. Contract

Base URL `http://localhost:8081/api/v1`. All ten endpoints keep their paths and bodies.

| Method | Path | Change |
|---|---|---|
| `POST` | `/comptes/{numero}/debit` | `Idempotency-Key`; 422 `SOLDE_INSUFFISANT` |
| `POST` | `/comptes/{numero}/credit` | `Idempotency-Key` |
| `POST` | `/comptes/virement` | 422 `SOLDE_INSUFFISANT` or `VIREMENT_MEME_COMPTE` |
| `GET` | `/comptes/{numero}/operations` | 404 for an unknown account (was an empty list) |
| all | | 400 on invalid input, 404 `COMPTE_NOT_FOUND`, 409 `COMPTE_ALREADY_EXISTS` |

The orchestrator puts the booking id in `reference`, so the account history shows which booking each operation belongs to.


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

## 4. Files to create (14)

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/BusinessException.java`

```java
package tn.enit.touroperateur.paiement.exception;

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

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/CompteAlreadyExistsException.java`

```java
package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;

public class CompteAlreadyExistsException extends BusinessException {
    public CompteAlreadyExistsException(String numero) {
        super(HttpStatus.CONFLICT, "COMPTE_ALREADY_EXISTS",
                "Le compte " + numero + " existe déjà");
    }
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/CompteNotFoundException.java`

```java
package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;

public class CompteNotFoundException extends BusinessException {
    public CompteNotFoundException(String numero) {
        super(HttpStatus.NOT_FOUND, "COMPTE_NOT_FOUND",
                "Compte " + numero + " introuvable");
    }
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/ErrorResponse.java`

```java
package tn.enit.touroperateur.paiement.exception;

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

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/FieldErrorDetail.java`

```java
package tn.enit.touroperateur.paiement.exception;

/** One invalid field or parameter of a VALIDATION_ERROR. */
public record FieldErrorDetail(String field, String message) {
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/GlobalExceptionHandler.java`

```java
package tn.enit.touroperateur.paiement.exception;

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
 * Maps every exception of the paiement service to an {@link ErrorResponse}.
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
                "Le compte a été modifié par une autre requête, veuillez réessayer", req, NO_DETAILS);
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

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/IdempotencyKeyReusedException.java`

```java
package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;

public class IdempotencyKeyReusedException extends BusinessException {
    public IdempotencyKeyReusedException(String cle) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "La clé d'idempotence " + cle + " a déjà servi pour une autre opération");
    }
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/SoldeInsuffisantException.java`

```java
package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;
import java.math.BigDecimal;

public class SoldeInsuffisantException extends BusinessException {
    public SoldeInsuffisantException(String numero, BigDecimal montant) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "SOLDE_INSUFFISANT",
                "Le solde du compte " + numero + " ne couvre pas " + montant.toPlainString());
    }
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/exception/VirementMemeCompteException.java`

```java
package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;

public class VirementMemeCompteException extends BusinessException {
    public VirementMemeCompteException(String numero) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "VIREMENT_MEME_COMPTE",
                "Virement du compte " + numero + " vers lui-même");
    }
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/idempotence/Idempotence.java`

```java
package tn.enit.touroperateur.paiement.idempotence;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.paiement.exception.IdempotencyKeyReusedException;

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

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/idempotence/RequeteTraitee.java`

```java
package tn.enit.touroperateur.paiement.idempotence;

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

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/idempotence/RequeteTraiteeRepository.java`

```java
package tn.enit.touroperateur.paiement.idempotence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RequeteTraiteeRepository extends JpaRepository<RequeteTraitee, String> {
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/observabilite/CorrelationFilter.java`

```java
package tn.enit.touroperateur.paiement.observabilite;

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

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/observabilite/HealthController.java`

```java
package tn.enit.touroperateur.paiement.observabilite;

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

## 5. Files to replace (12)

Full final content of each file.

### `paiement-service/pom.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.4.1</version>
        <relativePath/>
    </parent>
    <groupId>tn.enit.touroperateur</groupId>
    <artifactId>paiement-service</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <name>paiement-service</name>
    <description>Microservice Paiement (comptes et operations)</description>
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
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springdoc</groupId>
            <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
            <version>2.7.0</version>
        </dependency>
        <dependency>
            <groupId>com.h2database</groupId>
            <artifactId>h2</artifactId>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <scope>runtime</scope>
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

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/controller/CompteController.java`

```java
package tn.enit.touroperateur.paiement.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tn.enit.touroperateur.paiement.dto.*;
import tn.enit.touroperateur.paiement.service.CompteService;

@RestController
@RequestMapping("/api/v1/comptes")
@Validated
@Tag(name = "Comptes", description = "Comptes bancaires et operations de paiement")
public class CompteController {

    private final CompteService service;

    public CompteController(CompteService service) {
        this.service = service;
    }

    @Operation(summary = "P1 - Creer un compte")
    @PostMapping
    public ResponseEntity<CompteResponse> create(@Valid @RequestBody CreateCompteRequest req) {
        CompteResponse created = service.createCompte(req);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{numero}").buildAndExpand(created.numero()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @Operation(summary = "P2 - Lister les comptes")
    @GetMapping
    public ResponseEntity<List<CompteResponse>> getAll() {
        return ResponseEntity.ok(service.getAllComptes());
    }

    @Operation(summary = "P3 - Lire un compte")
    @GetMapping("/{numero}")
    public ResponseEntity<CompteResponse> getOne(@PathVariable String numero) {
        return ResponseEntity.ok(service.getCompte(numero));
    }

    @Operation(summary = "P4 - Corriger le solde")
    @PutMapping("/{numero}")
    public ResponseEntity<CompteResponse> updateSolde(@PathVariable String numero,
                                                      @Valid @RequestBody UpdateSoldeRequest req) {
        return ResponseEntity.ok(service.updateSolde(numero, req));
    }

    @Operation(summary = "P5 - Supprimer un compte")
    @DeleteMapping("/{numero}")
    public ResponseEntity<Void> delete(@PathVariable String numero) {
        service.deleteCompte(numero);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "P6 - Debiter un compte")
    @PostMapping("/{numero}/debit")
    public ResponseEntity<CompteResponse> debit(@PathVariable String numero, @Valid @RequestBody MontantRequest req,
                                                @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.debiter(numero, req, cle));
    }

    @Operation(summary = "P7 - Crediter un compte")
    @PostMapping("/{numero}/credit")
    public ResponseEntity<CompteResponse> credit(@PathVariable String numero, @Valid @RequestBody MontantRequest req,
                                                 @RequestHeader(value = "Idempotency-Key", required = false) String cle) {
        return ResponseEntity.ok(service.crediter(numero, req, cle));
    }

    @Operation(summary = "P8 - Virement entre deux comptes")
    @PostMapping("/virement")
    public ResponseEntity<VirementResponse> virement(@Valid @RequestBody VirementRequest req) {
        return ResponseEntity.ok(service.virement(req));
    }

    @Operation(summary = "P9 - Verifier si le solde est suffisant")
    @GetMapping("/{numero}/solde-suffisant")
    public ResponseEntity<SoldeCheckResponse> soldeSuffisant(@PathVariable String numero,
                                                             @RequestParam @Positive BigDecimal montant) {
        return ResponseEntity.ok(service.soldeSuffisant(numero, montant));
    }

    @Operation(summary = "P10 - Historique des operations (plus recentes d'abord)")
    @GetMapping("/{numero}/operations")
    public ResponseEntity<List<OperationResponse>> operations(@PathVariable String numero) {
        return ResponseEntity.ok(service.getOperations(numero));
    }
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/dto/CreateCompteRequest.java`

```java
package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record CreateCompteRequest(
        @NotNull @Pattern(regexp = "^[A-Z0-9-]{3,20}$") String numero,
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal soldeInitial) {}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/dto/MontantRequest.java`

```java
package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** La reference est optionnelle. */
public record MontantRequest(
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal montant,
        @Size(max = 50) String reference) {}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/dto/UpdateSoldeRequest.java`

```java
package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** Correction administrative du solde. */
public record UpdateSoldeRequest(@NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal solde) {}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/dto/VirementRequest.java`

```java
package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record VirementRequest(
        @NotBlank String compteSource,
        @NotBlank String compteDestination,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal montant,
        @Size(max = 50) String reference) {}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/entity/Compte.java`

```java
package tn.enit.touroperateur.paiement.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "comptes")
public class Compte {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String numero;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal solde;

    @Column(name = "date_creation", nullable = false)
    private LocalDateTime dateCreation;

    /** Verrou optimiste : deux debits simultanes ne peuvent pas partir du meme solde. */
    @Version
    private Long version;

    @OneToMany(mappedBy = "compte", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Operation> operations = new ArrayList<>();

    public Compte() {
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getNumero() { return numero; }
    public void setNumero(String numero) { this.numero = numero; }

    public BigDecimal getSolde() { return solde; }
    public void setSolde(BigDecimal solde) { this.solde = solde; }

    public LocalDateTime getDateCreation() { return dateCreation; }
    public void setDateCreation(LocalDateTime dateCreation) { this.dateCreation = dateCreation; }

    public List<Operation> getOperations() { return operations; }
    public void setOperations(List<Operation> operations) { this.operations = operations; }
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/repository/CompteRepository.java`

```java
package tn.enit.touroperateur.paiement.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.paiement.entity.Compte;

public interface CompteRepository extends JpaRepository<Compte, Long> {

    Optional<Compte> findByNumero(String numero);
    boolean existsByNumero(String numero);
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/service/CompteService.java`

```java
package tn.enit.touroperateur.paiement.service;

import java.math.BigDecimal;
import java.util.List;
import tn.enit.touroperateur.paiement.dto.*;

public interface CompteService {

    CompteResponse createCompte(CreateCompteRequest req);

    List<CompteResponse> getAllComptes();

    CompteResponse getCompte(String numero);

    CompteResponse updateSolde(String numero, UpdateSoldeRequest req);

    void deleteCompte(String numero);

    CompteResponse debiter(String numero, MontantRequest req, String cle);

    CompteResponse crediter(String numero, MontantRequest req, String cle);

    VirementResponse virement(VirementRequest req);

    SoldeCheckResponse soldeSuffisant(String numero, BigDecimal montant);

    List<OperationResponse> getOperations(String numero);
}
```

### `paiement-service/src/main/java/tn/enit/touroperateur/paiement/service/impl/CompteServiceImpl.java`

```java
package tn.enit.touroperateur.paiement.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.paiement.dto.*;
import tn.enit.touroperateur.paiement.entity.Compte;
import tn.enit.touroperateur.paiement.entity.Operation;
import tn.enit.touroperateur.paiement.entity.TypeOperation;
import tn.enit.touroperateur.paiement.exception.CompteAlreadyExistsException;
import tn.enit.touroperateur.paiement.exception.CompteNotFoundException;
import tn.enit.touroperateur.paiement.exception.SoldeInsuffisantException;
import tn.enit.touroperateur.paiement.exception.VirementMemeCompteException;
import tn.enit.touroperateur.paiement.idempotence.Idempotence;
import tn.enit.touroperateur.paiement.mapper.CompteMapper;
import tn.enit.touroperateur.paiement.repository.CompteRepository;
import tn.enit.touroperateur.paiement.repository.OperationRepository;
import tn.enit.touroperateur.paiement.service.CompteService;

@Service
public class CompteServiceImpl implements CompteService {

    private final CompteRepository compteRepository;
    private final OperationRepository operationRepository;
    private final CompteMapper mapper;
    private final Idempotence idempotence;

    public CompteServiceImpl(CompteRepository compteRepository,
                             OperationRepository operationRepository,
                             CompteMapper mapper,
                             Idempotence idempotence) {
        this.compteRepository = compteRepository;
        this.operationRepository = operationRepository;
        this.mapper = mapper;
        this.idempotence = idempotence;
    }

    // UC-P1
    @Override
    @Transactional
    public CompteResponse createCompte(CreateCompteRequest req) {
        if (compteRepository.existsByNumero(req.numero())) {
            throw new CompteAlreadyExistsException(req.numero());
        }
        Compte compte = compteRepository.save(mapper.toEntity(req));
        if (compte.getSolde().compareTo(BigDecimal.ZERO) > 0) {
            enregistrerOperation(compte, TypeOperation.CREDIT, compte.getSolde(), null);
        }
        return mapper.toResponse(compte);
    }

    // UC-P2
    @Override
    @Transactional(readOnly = true)
    public List<CompteResponse> getAllComptes() {
        return compteRepository.findAll().stream().map(mapper::toResponse).toList();
    }

    // UC-P3
    @Override
    @Transactional(readOnly = true)
    public CompteResponse getCompte(String numero) {
        return mapper.toResponse(findCompte(numero));
    }

    // UC-P4
    @Override
    @Transactional
    public CompteResponse updateSolde(String numero, UpdateSoldeRequest req) {
        Compte compte = findCompte(numero);
        BigDecimal nouveau = montant(req.solde());
        BigDecimal ecart = nouveau.subtract(compte.getSolde());
        compte.setSolde(nouveau);
        compteRepository.save(compte);
        enregistrerOperation(compte, TypeOperation.AJUSTEMENT, ecart, null);
        return mapper.toResponse(compte);
    }

    // UC-P5
    @Override
    @Transactional
    public void deleteCompte(String numero) {
        compteRepository.delete(findCompte(numero));
    }

    // UC-P6
    @Override
    @Transactional
    public CompteResponse debiter(String numero, MontantRequest req, String cle) {
        BigDecimal m = montant(req.montant());
        String operation = "debit:" + numero + ":" + m.toPlainString();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Compte compte = findCompte(numero);
        if (dejaTraitee) {
            return mapper.toResponse(compte);
        }
        exigerSolde(compte, m);
        idempotence.enregistrer(cle, operation);
        compte.setSolde(compte.getSolde().subtract(m));
        compteRepository.save(compte);
        enregistrerOperation(compte, TypeOperation.DEBIT, m, req.reference());
        return mapper.toResponse(compte);
    }

    // UC-P7
    @Override
    @Transactional
    public CompteResponse crediter(String numero, MontantRequest req, String cle) {
        BigDecimal m = montant(req.montant());
        String operation = "credit:" + numero + ":" + m.toPlainString();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Compte compte = findCompte(numero);
        if (dejaTraitee) {
            return mapper.toResponse(compte);
        }
        idempotence.enregistrer(cle, operation);
        compte.setSolde(compte.getSolde().add(m));
        compteRepository.save(compte);
        enregistrerOperation(compte, TypeOperation.CREDIT, m, req.reference());
        return mapper.toResponse(compte);
    }

    // UC-P8 : une seule transaction pour les deux comptes
    @Override
    @Transactional
    public VirementResponse virement(VirementRequest req) {
        if (req.compteSource().equals(req.compteDestination())) {
            throw new VirementMemeCompteException(req.compteSource());
        }
        Compte source = findCompte(req.compteSource());
        Compte destination = findCompte(req.compteDestination());
        BigDecimal m = montant(req.montant());

        exigerSolde(source, m);
        source.setSolde(source.getSolde().subtract(m));
        compteRepository.save(source);
        enregistrerOperation(source, TypeOperation.VIREMENT_EMIS, m, req.reference());

        destination.setSolde(destination.getSolde().add(m));
        compteRepository.save(destination);
        enregistrerOperation(destination, TypeOperation.VIREMENT_RECU, m, req.reference());

        return new VirementResponse(mapper.toResponse(source), mapper.toResponse(destination), req.reference());
    }

    // UC-P9 : lecture seule, aucune modification
    @Override
    @Transactional(readOnly = true)
    public SoldeCheckResponse soldeSuffisant(String numero, BigDecimal montant) {
        Compte compte = findCompte(numero);
        BigDecimal m = montant(montant);
        boolean suffisant = compte.getSolde().compareTo(m) >= 0;
        return new SoldeCheckResponse(compte.getNumero(), mapper.toResponse(compte).solde(), m, suffisant);
    }

    // UC-P10 : du plus recent au plus ancien
    @Override
    @Transactional(readOnly = true)
    public List<OperationResponse> getOperations(String numero) {
        findCompte(numero);
        return operationRepository.findByCompteNumeroOrderByDateOperationDescIdDesc(numero)
                .stream().map(mapper::toResponse).toList();
    }

    private Compte findCompte(String numero) {
        return compteRepository.findByNumero(numero).orElseThrow(() -> new CompteNotFoundException(numero));
    }

    /** Verifie au moment du debit, dans la meme transaction : solde-suffisant seul ne garantit rien. */
    private static void exigerSolde(Compte compte, BigDecimal montant) {
        if (compte.getSolde().compareTo(montant) < 0) {
            throw new SoldeInsuffisantException(compte.getNumero(), montant);
        }
    }

    private void enregistrerOperation(Compte c, TypeOperation type, BigDecimal montant, String reference) {
        Operation op = new Operation();
        op.setCompte(c);
        op.setType(type);
        op.setMontant(montant);
        op.setSoldeApres(c.getSolde());
        op.setReference(reference);
        op.setDateOperation(LocalDateTime.now());
        c.getOperations().add(op);
        operationRepository.save(op);
    }

    private static BigDecimal montant(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
```

### `paiement-service/src/main/resources/application.yml`

```yaml
server:
  port: 8081

logging.pattern.correlation: "[%X{correlationId:-}] "
spring:
  mvc:
    problemdetails:
      enabled: false
  application:
    name: paiement-service
  datasource:
    url: jdbc:h2:mem:paiementdb
    username: sa
    password:
  jpa:
    hibernate:
      ddl-auto: update
    defer-datasource-initialization: true
    show-sql: false
  h2:
    console:
      enabled: true

springdoc:
  swagger-ui:
    path: /swagger-ui.html
```

### `paiement-service/src/main/resources/data.sql`

```sql
INSERT INTO comptes (numero, solde, date_creation, version) VALUES
 ('CPT-0001',    1500.00, CURRENT_TIMESTAMP, 0),
 ('CPT-0002',     300.00, CURRENT_TIMESTAMP, 0),
 ('CPT-AGENCE', 10000.00, CURRENT_TIMESTAMP, 0);
```

---

## 6. Acceptance test

Starts the real service on a free port with an in-memory database and calls it over HTTP. It includes simultaneous requests.

### `paiement-service/src/test/java/tn/enit/touroperateur/paiement/ContratPaiementTest.java`

```java
package tn.enit.touroperateur.paiement;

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

/** Contract between paiement and the tour orchestrator. Do not change this file: change the service until it passes. */
class ContratPaiementTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext app;
    private static String base;

    private record Rep(int status, JsonNode body, HttpResponse<String> raw) {
        String code() { return body.path("code").asText(); }
    }

    @BeforeAll
    static void start() {
        app = SpringApplication.run(PaiementServiceApplication.class, "--server.port=0",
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
        assertEquals(405, call("DELETE", "/api/v1/comptes", null).status());
    }

    private static String create(String balance) throws Exception {
        String numero = "T-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Rep r = call("POST", "/api/v1/comptes", "{\"numero\":\"" + numero + "\",\"soldeInitial\":" + balance + "}");
        assertEquals(201, r.status(), r.body().toString());
        return "/api/v1/comptes/" + numero;
    }

    private static void expectBalance(String expected, String compte) throws Exception {
        java.math.BigDecimal solde = call("GET", compte, null).body().path("solde").decimalValue();
        assertTrue(new java.math.BigDecimal(expected).compareTo(solde) == 0, "expected " + expected + ", was " + solde);
    }

    @Test
    void defaultPortIs8081() throws Exception {
        try (java.io.InputStream in = getClass().getResourceAsStream("/application.yml")) {
            assertTrue(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).contains("port: 8081"),
                    "server.port must be 8081");
        }
    }

    @Test
    void debitThenCredit() throws Exception {
        String compte = create("500");
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":120.50,\"reference\":\"BK-1\"}").status());
        expectBalance("379.50", compte);
        assertEquals(200, call("POST", compte + "/credit", "{\"montant\":120.50,\"reference\":\"BK-1\"}").status());
        expectBalance("500", compte);
        assertEquals("BK-1", call("GET", compte + "/operations", null).body().path(0).path("reference").asText());
    }

    @Test
    void debitNeverGoesBelowZero() throws Exception {
        String compte = create("100");
        expectError(call("POST", compte + "/debit", "{\"montant\":100.01}"), 422, "SOLDE_INSUFFISANT");
        expectBalance("100", compte);
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":100}").status());
        expectBalance("0", compte);
    }

    @Test
    void sameKeyIsAppliedOnce() throws Exception {
        String compte = create("100");
        String k = UUID.randomUUID().toString();
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":60}", key(k)).status());
        // The balance is now 40: a replay must still answer 200, not 422.
        assertEquals(200, call("POST", compte + "/debit", "{\"montant\":60}", key(k)).status());
        expectBalance("40", compte);
        assertEquals(2, call("GET", compte + "/operations", null).body().size());
        expectError(call("POST", compte + "/debit", "{\"montant\":10}", key(k)), 409, "IDEMPOTENCY_KEY_REUSED");
        String k2 = UUID.randomUUID().toString();
        call("POST", compte + "/credit", "{\"montant\":60}", key(k2));
        call("POST", compte + "/credit", "{\"montant\":60}", key(k2));
        expectBalance("100", compte);
    }

    @Test
    void simultaneousDebitsNeverOverdraw() throws Exception {
        String compte = create("300");
        List<Integer> codes = together(12, i -> key(UUID.randomUUID().toString()), compte + "/debit", "{\"montant\":100}");
        long ok = codes.stream().filter(c -> c == 200).count();
        assertTrue(codes.stream().allMatch(c -> c == 200 || c == 409 || c == 422), "codes " + codes);
        expectBalance(String.valueOf(300 - 100 * ok), compte);
        String other = create("300");
        String k = UUID.randomUUID().toString();
        List<Integer> same = together(6, i -> key(k), other + "/debit", "{\"montant\":100}");
        assertTrue(same.stream().allMatch(c -> c == 200 || c == 409), "codes " + same);
        expectBalance("200", other);
    }

    @Test
    void balanceCheck() throws Exception {
        String compte = create("100");
        assertEquals("true", call("GET", compte + "/solde-suffisant?montant=100", null).body().path("suffisant").asText());
        Rep no = call("GET", compte + "/solde-suffisant?montant=100.01", null);
        assertEquals(200, no.status());
        assertEquals("false", no.body().path("suffisant").asText());
    }

    @Test
    void transfer() throws Exception {
        String a = create("100");
        String b = create("0");
        String na = a.substring(a.lastIndexOf('/') + 1);
        String nb = b.substring(b.lastIndexOf('/') + 1);
        String body = "{\"compteSource\":\"" + na + "\",\"compteDestination\":\"" + nb + "\",\"montant\":70}";
        assertEquals(200, call("POST", "/api/v1/comptes/virement", body).status());
        expectBalance("30", a);
        expectBalance("70", b);
        expectError(call("POST", "/api/v1/comptes/virement", body), 422, "SOLDE_INSUFFISANT");
        expectError(call("POST", "/api/v1/comptes/virement", body.replace(nb, na)), 422, "VIREMENT_MEME_COMPTE");
    }

    @Test
    void errors() throws Exception {
        expectError(call("GET", "/api/v1/comptes/NOPE", null), 404, "COMPTE_NOT_FOUND");
        expectError(call("GET", "/api/v1/comptes/NOPE/operations", null), 404, "COMPTE_NOT_FOUND");
        expectError(call("GET", "/api/v1/comptes/NOPE/solde-suffisant?montant=1", null), 404, "COMPTE_NOT_FOUND");
        expectError(call("POST", "/api/v1/comptes/NOPE/debit", "{\"montant\":1}"), 404, "COMPTE_NOT_FOUND");
        expectError(call("POST", "/api/v1/comptes", "{\"numero\":\"CPT-0001\",\"soldeInitial\":1}"), 409, "COMPTE_ALREADY_EXISTS");
        expectError(call("POST", "/api/v1/comptes/CPT-0001/debit", "{\"montant\":-5}"), 400, "VALIDATION_ERROR");
        expectError(call("POST", "/api/v1/comptes/CPT-0001/debit", "{\"montant\":"), 400, "MALFORMED_REQUEST");
        expectError(call("GET", "/api/v1/comptes/CPT-0001/solde-suffisant", null), 400, "MISSING_PARAMETER");
    }
}
```

---

## 7. Done when

- [ ] `mvn test` is green in `paiement-service/`, including `ContratPaiementTest` and the tests that already existed
- [ ] `git diff --stat main` lists only files under `paiement-service/`
- [ ] The service starts with `mvn spring-boot:run` and `GET /health/ready` answers `{"status":"UP",...}`
- [ ] The branch is pushed and a pull request to `main` is open
