package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

public class ChambreTypeAlreadyExistsException extends BusinessException {

    public ChambreTypeAlreadyExistsException(String type) {
        super(HttpStatus.CONFLICT, "CHAMBRE_TYPE_ALREADY_EXISTS", "Le type de chambre '" + type + "' existe déjà");
    }
}
