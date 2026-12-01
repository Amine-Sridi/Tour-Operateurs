package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

public class ChambresIndisponiblesException extends BusinessException {

    public ChambresIndisponiblesException(Long id, String type, int demandees, int disponibles) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CHAMBRES_INDISPONIBLES",
                "Chambre " + id + " (" + type + "): " + demandees + " demandées, " + disponibles + " disponibles");
    }
}
