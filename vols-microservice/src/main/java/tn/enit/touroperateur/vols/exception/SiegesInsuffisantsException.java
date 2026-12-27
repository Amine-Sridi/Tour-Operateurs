package tn.enit.touroperateur.vols.exception;

import org.springframework.http.HttpStatus;

public class SiegesInsuffisantsException extends BusinessException {
    public SiegesInsuffisantsException(String numero, int demandes, int disponibles) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "SIEGES_INSUFFISANTS",
                "Vol " + numero + ": " + demandes + " sièges demandés, " + disponibles + " disponibles");
    }
}
