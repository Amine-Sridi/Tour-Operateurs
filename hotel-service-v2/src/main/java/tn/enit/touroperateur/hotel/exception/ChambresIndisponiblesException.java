package tn.enit.touroperateur.hotel.exception;

import org.springframework.http.HttpStatus;

/** 422: more rooms requested than are free. */
public class ChambresIndisponiblesException extends BusinessException {

    public ChambresIndisponiblesException(Long id, String type, int demandees, int disponibles) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "CHAMBRES_INDISPONIBLES",
                String.format("Chambre %d (%s): %d demandées, %d disponibles", id, type, demandees, disponibles));
    }
}
