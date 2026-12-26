package tn.enit.touroperateur.tour.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tn.enit.touroperateur.tour.client.RefusMetierException;
import tn.enit.touroperateur.tour.saga.VerrouPerduException;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/** Toutes les erreurs sortent dans le format {@link ErrorResponse}, commun aux quatre services. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> metier(BusinessException ex, HttpServletRequest req) {
        return build(ex.getStatus(), ex.getCode(), ex.getMessage(), req, List.of());
    }

    /** Refus d'un participant pendant un devis : on garde son statut et son code. */
    @ExceptionHandler(RefusMetierException.class)
    public ResponseEntity<ErrorResponse> refus(RefusMetierException ex, HttpServletRequest req) {
        return build(HttpStatusCode.valueOf(ex.getStatut()), ex.getCode(), ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> corpsInvalide(MethodArgumentNotValidException ex, HttpServletRequest req) {
        List<FieldErrorDetail> details = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldErrorDetail(e.getField(), e.getDefaultMessage()))
                .sorted(Comparator.comparing(FieldErrorDetail::field))
                .toList();
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Requête invalide", req, details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> parametreInvalide(ConstraintViolationException ex, HttpServletRequest req) {
        List<FieldErrorDetail> details = ex.getConstraintViolations().stream()
                .map(v -> {
                    String chemin = v.getPropertyPath().toString();
                    return new FieldErrorDetail(chemin.substring(chemin.lastIndexOf('.') + 1), v.getMessage());
                })
                .sorted(Comparator.comparing(FieldErrorDetail::field))
                .toList();
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Paramètre(s) invalide(s)", req, details);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> illisible(HttpMessageNotReadableException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Corps de requête illisible ou mal formé", req, List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> mauvaisType(MethodArgumentTypeMismatchException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "Paramètre '" + ex.getName() + "' invalide", req, List.of());
    }

    @ExceptionHandler(ServletRequestBindingException.class)
    public ResponseEntity<ErrorResponse> parametreManquant(ServletRequestBindingException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "MISSING_PARAMETER", "Paramètre ou en-tête obligatoire manquant", req, List.of());
    }

    /** Deux écritures simultanées sur la même réservation, ou saga reprise par une autre exécution. */
    @ExceptionHandler({OptimisticLockingFailureException.class, VerrouPerduException.class})
    public ResponseEntity<ErrorResponse> conflit(RuntimeException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                "La réservation est modifiée par une autre requête, consultez son état", req, List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> autre(Exception ex, HttpServletRequest req) {
        // Erreurs HTTP de Spring (404 sur une URL inconnue, 405, 415...) : garder leur statut.
        if (ex instanceof org.springframework.web.ErrorResponse e) {
            HttpStatusCode statut = e.getStatusCode();
            String code = statut instanceof HttpStatus s ? s.name() : "HTTP_" + statut.value();
            return ResponseEntity.status(statut).headers(e.getHeaders())
                    .body(corps(statut, code, "Requête non prise en charge", req, List.of()));
        }
        log.error("Erreur inattendue sur {} {}", req.getMethod(), req.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Erreur interne inattendue", req, List.of());
    }

    private static ResponseEntity<ErrorResponse> build(HttpStatusCode statut, String code, String message,
                                                       HttpServletRequest req, List<FieldErrorDetail> details) {
        return ResponseEntity.status(statut).body(corps(statut, code, message, req, details));
    }

    public static ErrorResponse corps(HttpStatusCode statut, String code, String message,
                                      HttpServletRequest req, List<FieldErrorDetail> details) {
        String libelle = statut instanceof HttpStatus s ? s.getReasonPhrase() : "";
        return new ErrorResponse(Instant.now(), statut.value(), libelle, code, message, req.getRequestURI(), details);
    }
}
