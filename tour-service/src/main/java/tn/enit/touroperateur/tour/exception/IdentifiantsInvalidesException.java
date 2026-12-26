package tn.enit.touroperateur.tour.exception;

import org.springframework.http.HttpStatus;

public class IdentifiantsInvalidesException extends BusinessException {
    public IdentifiantsInvalidesException() {
        super(HttpStatus.UNAUTHORIZED, "IDENTIFIANTS_INVALIDES", "Utilisateur ou mot de passe incorrect");
    }
}
