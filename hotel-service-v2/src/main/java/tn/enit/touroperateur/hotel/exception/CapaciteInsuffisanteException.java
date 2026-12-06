package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

/** 422: the requested rooms cannot hold the requested number of people. */
public class CapaciteInsuffisanteException extends BusinessException {

    public CapaciteInsuffisanteException(Long id, int capacite, int nombreChambres, int nombrePersonnes) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CAPACITE_INSUFFISANTE",
                String.format("%d chambre(s) de capacité %d pour %d personnes", nombreChambres, capacite, nombrePersonnes));
    }
}
