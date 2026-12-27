package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;

public class CompteNotFoundException extends BusinessException {
    public CompteNotFoundException(String numero) {
        super(HttpStatus.NOT_FOUND, "COMPTE_NOT_FOUND",
                "Compte " + numero + " introuvable");
    }
}
