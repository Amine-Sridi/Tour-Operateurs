package tn.enit.touroperateur.paiement.exception;

import org.springframework.http.HttpStatus;

public class VirementMemeCompteException extends BusinessException {
    public VirementMemeCompteException(String numero) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "VIREMENT_MEME_COMPTE",
                "Virement du compte " + numero + " vers lui-même");
    }
}
