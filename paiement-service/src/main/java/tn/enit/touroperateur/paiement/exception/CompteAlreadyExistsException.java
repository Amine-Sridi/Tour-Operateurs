package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;

public class CompteAlreadyExistsException extends BusinessException {
    public CompteAlreadyExistsException(String numero) {
        super(HttpStatus.CONFLICT, "COMPTE_ALREADY_EXISTS",
                "Le compte " + numero + " existe déjà");
    }
}
