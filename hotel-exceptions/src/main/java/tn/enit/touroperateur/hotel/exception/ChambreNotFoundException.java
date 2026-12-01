package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

public class ChambreNotFoundException extends BusinessException {

    public ChambreNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "CHAMBRE_NOT_FOUND", "Chambre " + id + " introuvable");
    }
}
