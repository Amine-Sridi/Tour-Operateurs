package tn.enit.touroperateur.tour.exception;

import org.springframework.http.HttpStatus;
import tn.enit.touroperateur.tour.entity.StatutReservation;

public class ReservationNonAnnulableException extends BusinessException {
    public ReservationNonAnnulableException(String id, StatutReservation statut) {
        super(HttpStatus.CONFLICT, "RESERVATION_NON_ANNULABLE",
                "Réservation " + id + " : annulation impossible dans l'état " + statut);
    }
}
