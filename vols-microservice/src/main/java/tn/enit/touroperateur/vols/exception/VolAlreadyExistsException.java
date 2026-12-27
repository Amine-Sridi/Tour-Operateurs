package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

public class VolAlreadyExistsException extends BusinessException {
    public VolAlreadyExistsException(String numero) {
        super(HttpStatus.CONFLICT, "VOL_ALREADY_EXISTS",
                "Le vol " + numero + " existe déjà");
    }
}
