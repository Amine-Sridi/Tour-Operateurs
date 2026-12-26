package tn.enit.touroperateur.tour.exception;

import org.springframework.http.HttpStatus;

public class CleIdempotenceReutiliseeException extends BusinessException {
    public CleIdempotenceReutiliseeException() {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "Cette clé d'idempotence a déjà servi pour une demande différente");
    }
}
