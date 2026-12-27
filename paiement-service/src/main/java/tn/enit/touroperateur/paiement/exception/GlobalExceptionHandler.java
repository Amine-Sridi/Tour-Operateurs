package tn.enit.touroperateur.paiement.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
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

    /**
     * Stale {@code @Version}, or a deadlock or lock timeout in the database (two transfers in opposite
     * directions). In every case the transaction was rolled back: nothing changed, so 409 and not 500.
     */
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<ErrorResponse> handleConcurrency(ConcurrencyFailureException ex, HttpServletRequest req) {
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
