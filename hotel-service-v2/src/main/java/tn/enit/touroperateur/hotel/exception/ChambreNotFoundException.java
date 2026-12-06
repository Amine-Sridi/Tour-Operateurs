package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

/** 404: no room category with this id. */
public class ChambreNotFoundException extends BusinessException {

    public ChambreNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "CHAMBRE_NOT_FOUND",
                String.format("Chambre %d introuvable", id));
    }
}
