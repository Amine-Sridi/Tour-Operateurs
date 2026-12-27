package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

public class VolNotFoundException extends BusinessException {
    public VolNotFoundException(String numero) {
        super(HttpStatus.NOT_FOUND, "VOL_NOT_FOUND",
                "Vol " + numero + " introuvable");
    }
}
