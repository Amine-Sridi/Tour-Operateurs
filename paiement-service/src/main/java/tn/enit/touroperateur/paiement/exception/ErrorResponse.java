package tn.enit.touroperateur.paiement.exception;

import java.time.Instant;
import java.util.List;

/**
 * Body of every error of the paiement service (contract shared with the orchestrator).
 *
 * @param error   HTTP reason phrase, e.g. "Unprocessable Entity"
 * @param code    machine-readable error code, e.g. "SOLDE_INSUFFISANT"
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
