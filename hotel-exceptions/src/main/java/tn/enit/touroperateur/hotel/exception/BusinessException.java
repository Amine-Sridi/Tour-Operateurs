package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

/** Base class of every business error of the hotel service: carries the HTTP status and the error code. */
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
