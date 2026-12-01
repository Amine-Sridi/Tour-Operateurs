package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

public class CapaciteInsuffisanteException extends BusinessException {

    public CapaciteInsuffisanteException(Long id, int capacite, int nombreChambres, int nombrePersonnes) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CAPACITE_INSUFFISANTE",
                nombreChambres + " chambre(s) de capacité " + capacite + " pour " + nombrePersonnes + " personnes");
    }
}
