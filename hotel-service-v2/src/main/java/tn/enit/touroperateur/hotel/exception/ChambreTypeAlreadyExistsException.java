package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

/** 409: the {@code type} is already used by another room category. */
public class ChambreTypeAlreadyExistsException extends BusinessException {

    public ChambreTypeAlreadyExistsException(String type) {
        super(HttpStatus.CONFLICT, "CHAMBRE_TYPE_ALREADY_EXISTS",
                String.format("Le type de chambre '%s' existe déjà", type));
    }
}
