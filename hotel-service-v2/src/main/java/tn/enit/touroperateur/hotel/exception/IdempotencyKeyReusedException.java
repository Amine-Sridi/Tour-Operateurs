package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

public class IdempotencyKeyReusedException extends BusinessException {
    public IdempotencyKeyReusedException(String cle) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "La clé d'idempotence " + cle + " a déjà servi pour une autre opération");
    }
}
