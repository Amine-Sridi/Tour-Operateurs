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
