package tn.enit.touroperateur.tour.exception;

import org.springframework.http.HttpStatus;

/** Renvoyée aussi pour la réservation d'un autre client : on ne révèle pas qu'elle existe. */
public class ReservationNotFoundException extends BusinessException {
    public ReservationNotFoundException(String id) {
        super(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND", "Réservation " + id + " introuvable");
    }
}
